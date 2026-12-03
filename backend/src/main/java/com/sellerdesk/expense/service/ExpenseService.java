package com.sellerdesk.expense.service;

import com.sellerdesk.audit.service.AuditAction;
import com.sellerdesk.audit.service.Audited;
import com.sellerdesk.auth.model.User;
import com.sellerdesk.auth.service.UserService;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.expense.dto.CreateExpenseRequest;
import com.sellerdesk.expense.dto.ExpensePage;
import com.sellerdesk.expense.dto.ExpenseResponse;
import com.sellerdesk.expense.dto.UpdateExpenseRequest;
import com.sellerdesk.expense.model.Expense;
import com.sellerdesk.expense.model.ExpenseCategory;
import com.sellerdesk.expense.repository.ExpenseQueryRepository;
import com.sellerdesk.expense.repository.ExpenseRepository;
import com.sellerdesk.common.error.FieldValidationException;
import com.sellerdesk.order.service.OrderRules;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.bson.types.ObjectId;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/**
 * The expense book (docs/modules/PROFIT.md §2, §7.1).
 *
 * <p>The shop is always {@link CurrentUser#shopId()}; another shop's expense is 404. Every write is
 * one document (insert, or a conditional update), so no transaction is needed. After every write an
 * {@link ExpenseChangedEvent} tells the profit module to drop the shop's cached numbers.
 */
@Service
@RequiredArgsConstructor
public class ExpenseService {

    private final ExpenseRepository repository;
    private final ExpenseQueryRepository queryRepository;
    private final UserService userService;
    private final CurrentUser currentUser;
    private final Clock clock;
    private final ApplicationEventPublisher events;

    /** @param created false when the same {@code requestId} was sent before (the first expense is returned) */
    public record CreateResult(ExpenseResponse response, boolean created) {
    }

    // ==== Read ===========================================================================

    public ExpenseResponse get(String expenseId) {
        return toResponse(load(currentUser.shopId(), expenseId));
    }

    /**
     * @param from     Dhaka day {@code YYYY-MM-DD}, inclusive ({@code expenseDate})
     * @param to       Dhaka day, inclusive
     * @param archived {@code false} (default), {@code true} or {@code all}
     */
    public ExpensePage list(String from, String to, String category, String archived, int page, int size) {
        Instant fromInstant = OrderRules.startOfDay(from, "from");
        Instant toExclusive = OrderRules.endOfDay(to, "to");
        if (fromInstant != null && toExclusive != null && !fromInstant.isBefore(toExclusive)) {
            throw new FieldValidationException("from", "must not be after to");
        }
        ExpenseQueryRepository.ListResult result = queryRepository.list(currentUser.shopId(),
                new ExpenseQueryRepository.ListFilter(archivedFilter(archived), category(category), fromInstant,
                        toExclusive, page, size));
        return ExpensePage.of(result.content().stream().map(ExpenseService::toResponse).toList(), page, size,
                result.totalElements(), result.totalAmount());
    }

    // ==== Write ==========================================================================

    /** A repeated {@code requestId} returns the first expense (same body) or 409 (different body). */
    @Audited(action = AuditAction.EXPENSE_CREATED, targetType = "EXPENSE", targetId = "#result.response().id()",
            condition = "#result.created()",
            summary = "'Expense recorded: ' + #request.category().name()",
            details = {"category=#request.category().name()", "amount=#request.amount()"})
    public CreateResult create(CreateExpenseRequest request) {
        String shopId = currentUser.shopId();
        String note = ExpenseRules.text(request.note());
        ExpenseRules.requireNoteForOther(request.category(), note);
        LocalDate day = ExpenseRules.expenseDay(request.expenseDate(), "expenseDate", clock);
        String requestKey = request.requestId().toLowerCase(Locale.ROOT);

        Optional<Expense> earlier = repository.findByShopIdAndRequestId(shopId, requestKey);
        if (earlier.isPresent()) {
            return replay(earlier.get(), request, day, note);
        }
        Expense e = new Expense();
        e.setShopId(shopId);
        e.setCategory(request.category());
        e.setAmount(request.amount());
        e.setExpenseDate(ExpenseRules.startOf(day));
        e.setNote(note);
        e.setRequestId(requestKey);
        e.setArchived(false);
        Actor actor = actor(shopId);
        e.setCreatedBy(actor.id());
        e.setCreatedByName(actor.name());
        try {
            Expense saved = repository.insert(e);
            events.publishEvent(new ExpenseChangedEvent(shopId));
            return new CreateResult(toResponse(saved), true);
        } catch (DuplicateKeyException ex) {
            // A parallel request with the same requestId was saved first; the unique index stopped us.
            Expense winner = repository.findByShopIdAndRequestId(shopId, requestKey).orElseThrow(() -> ex);
            return replay(winner, request, day, note);
        }
    }

    /** Only the fields sent change. Archived → 409 EXPENSE_ARCHIVED; stale version → 409 CONCURRENT_MODIFICATION. */
    @Audited(action = AuditAction.EXPENSE_UPDATED, targetType = "EXPENSE", targetId = "#expenseId",
            summary = "'Expense updated: ' + #result.category().name()",
            details = {"category=#result.category().name()", "amount=#result.amount()"})
    public ExpenseResponse update(String expenseId, UpdateExpenseRequest request) {
        String shopId = currentUser.shopId();
        Expense e = load(shopId, expenseId);
        if (e.isArchived()) {
            throw ExpenseErrors.archived();
        }
        ExpenseCategory category = request.category() != null ? request.category() : e.getCategory();
        String note = request.note() != null ? ExpenseRules.text(request.note()) : e.getNote();
        ExpenseRules.requireNoteForOther(category, note);
        Instant date = request.expenseDate() != null
                ? ExpenseRules.startOf(ExpenseRules.expenseDay(request.expenseDate(), "expenseDate", clock))
                : e.getExpenseDate();
        long amount = request.amount() != null ? request.amount() : e.getAmount();

        Update update = new Update();
        boolean changed = false;
        if (category != e.getCategory()) {
            update.set("category", category);
            changed = true;
        }
        if (amount != e.getAmount()) {
            update.set("amount", amount);
            changed = true;
        }
        if (!date.equals(e.getExpenseDate())) {
            update.set("expenseDate", date);
            changed = true;
        }
        if (!Objects.equals(note, e.getNote())) {
            if (note == null) {
                update.unset("note");
            } else {
                update.set("note", note);
            }
            changed = true;
        }
        if (!changed && Objects.equals(e.getVersion(), request.version())) {
            return toResponse(e);
        }
        Actor actor = actor(shopId);
        update.set("updatedBy", new ObjectId(actor.id())).set("updatedByName", actor.name())
                .set("updatedAt", Instant.now(clock));
        if (!queryRepository.updateIfCurrent(shopId, expenseId, request.version(), update)) {
            throw load(shopId, expenseId).isArchived() ? ExpenseErrors.archived() : ExpenseErrors.staleVersion();
        }
        events.publishEvent(new ExpenseChangedEvent(shopId));
        return toResponse(load(shopId, expenseId));
    }

    /** Takes the expense out of every total. Archiving again changes nothing. */
    @Audited(action = AuditAction.EXPENSE_ARCHIVED, targetType = "EXPENSE", targetId = "#expenseId",
            summary = "'Expense archived: ' + #result.category().name()",
            details = {"category=#result.category().name()", "amount=#result.amount()"})
    public ExpenseResponse archive(String expenseId) {
        String shopId = currentUser.shopId();
        load(shopId, expenseId);
        Actor actor = actor(shopId);
        Instant now = Instant.now(clock);
        Update update = new Update().set("archivedAt", now).set("archivedBy", new ObjectId(actor.id()))
                .set("archivedByName", actor.name()).set("updatedAt", now);
        if (queryRepository.archiveIfActive(shopId, expenseId, update)) {
            events.publishEvent(new ExpenseChangedEvent(shopId));
        }
        return toResponse(load(shopId, expenseId));
    }

    // ==== Helpers ========================================================================

    private CreateResult replay(Expense earlier, CreateExpenseRequest request, LocalDate day, String note) {
        boolean same = earlier.getCategory() == request.category() && earlier.getAmount() == request.amount()
                && earlier.getExpenseDate().equals(ExpenseRules.startOf(day)) && Objects.equals(earlier.getNote(), note);
        if (!same) {
            throw ExpenseErrors.requestIdReused();
        }
        return new CreateResult(toResponse(earlier), false);
    }

    static ExpenseResponse toResponse(Expense e) {
        return new ExpenseResponse(e.getId(), e.getCategory(), e.getAmount(), ExpenseRules.dhakaDay(e.getExpenseDate()),
                e.getNote(), e.isArchived(), e.getArchivedAt(), e.getArchivedByName(), e.getCreatedByName(),
                e.getCreatedAt(), e.getUpdatedByName(), e.getUpdatedAt(), e.getVersion() == null ? 0 : e.getVersion());
    }

    private Expense load(String shopId, String expenseId) {
        if (expenseId == null || !ObjectId.isValid(expenseId)) {
            throw ExpenseErrors.notFound();
        }
        return repository.findByIdAndShopId(expenseId, shopId).orElseThrow(ExpenseErrors::notFound);
    }

    private static Boolean archivedFilter(String value) {
        String v = ExpenseRules.text(value);
        if (v == null) {
            return Boolean.FALSE;
        }
        return switch (v.toLowerCase(Locale.ROOT)) {
            case "false" -> Boolean.FALSE;
            case "true" -> Boolean.TRUE;
            case "all" -> null;
            default -> throw new FieldValidationException("archived", "must be false, true or all");
        };
    }

    private static ExpenseCategory category(String value) {
        String v = ExpenseRules.text(value);
        if (v == null) {
            return null;
        }
        try {
            return ExpenseCategory.valueOf(v.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new FieldValidationException("category", "must be one of ADS, PACKAGING, SALARY, RENT, UTILITIES, OTHER");
        }
    }

    private record Actor(String id, String name) {
    }

    private Actor actor(String shopId) {
        String userId = currentUser.userId();
        String name = userService.findInShop(userId, shopId).map(User::getName).orElse("Unknown user");
        return new Actor(userId, name);
    }
}
