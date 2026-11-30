package com.sellerdesk.expense.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sellerdesk.auth.service.UserService;
import com.sellerdesk.common.error.AppException;
import com.sellerdesk.common.error.FieldValidationException;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.expense.dto.CreateExpenseRequest;
import com.sellerdesk.expense.dto.UpdateExpenseRequest;
import com.sellerdesk.expense.model.Expense;
import com.sellerdesk.expense.model.ExpenseCategory;
import com.sellerdesk.expense.repository.ExpenseQueryRepository;
import com.sellerdesk.expense.repository.ExpenseRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;

/** Business rules of the expense book (docs/modules/PROFIT.md §2, §7.1), without a database. */
class ExpenseServiceTest {

    private static final String SHOP = new ObjectId().toHexString();
    private static final String USER = new ObjectId().toHexString();
    private static final String EXPENSE = new ObjectId().toHexString();
    /** 2026-12-05 03:00 Dhaka: "today" is 2026-12-05 in Dhaka. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-04T21:00:00Z"), ZoneOffset.UTC);

    private ExpenseRepository repository;
    private ExpenseQueryRepository queryRepository;
    private ApplicationEventPublisher events;
    private ExpenseService service;

    @BeforeEach
    void setUp() {
        repository = mock(ExpenseRepository.class);
        queryRepository = mock(ExpenseQueryRepository.class);
        events = mock(ApplicationEventPublisher.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.shopId()).thenReturn(SHOP);
        when(currentUser.userId()).thenReturn(USER);
        service = new ExpenseService(repository, queryRepository, mock(UserService.class), currentUser, CLOCK, events);
        when(repository.findByShopIdAndRequestId(any(), any())).thenReturn(Optional.empty());
        when(repository.insert(any(Expense.class))).thenAnswer(inv -> {
            Expense e = inv.getArgument(0);
            e.setId(EXPENSE);
            e.setVersion(0L);
            return e;
        });
    }

    private static CreateExpenseRequest request(String requestId, ExpenseCategory category, long amount, String date, String note) {
        return new CreateExpenseRequest(requestId, category, amount, date, note);
    }

    @Test
    void createStoresDhakaMidnightAndTellsProfit() {
        var result = service.create(request(UUID.randomUUID().toString(), ExpenseCategory.ADS, 30_000, "2026-11-15", "  Boost  "));

        ArgumentCaptor<Expense> saved = ArgumentCaptor.forClass(Expense.class);
        verify(repository).insert(saved.capture());
        Expense e = saved.getValue();
        assertThat(e.getShopId()).isEqualTo(SHOP);
        assertThat(e.getExpenseDate()).isEqualTo(Instant.parse("2026-11-14T18:00:00Z")); // 00:00 Dhaka
        assertThat(e.getNote()).isEqualTo("Boost");
        assertThat(e.isArchived()).isFalse();
        assertThat(result.created()).isTrue();
        assertThat(result.response().expenseDate()).isEqualTo(LocalDate.of(2026, 11, 15));
        verify(events).publishEvent(new ExpenseChangedEvent(SHOP));
    }

    @Test
    void sameRequestIdReturnsTheFirstExpenseOrConflicts() {
        String requestId = UUID.randomUUID().toString();
        Expense earlier = new Expense();
        earlier.setId(EXPENSE);
        earlier.setCategory(ExpenseCategory.RENT);
        earlier.setAmount(20_000);
        earlier.setExpenseDate(Instant.parse("2026-11-29T18:00:00Z"));
        earlier.setVersion(0L);
        when(repository.findByShopIdAndRequestId(SHOP, requestId)).thenReturn(Optional.of(earlier));

        var again = service.create(request(requestId, ExpenseCategory.RENT, 20_000, "2026-11-30", null));
        assertThat(again.created()).isFalse();
        assertThat(again.response().id()).isEqualTo(EXPENSE);
        verify(repository, never()).insert(any(Expense.class));

        assertThatThrownBy(() -> service.create(request(requestId, ExpenseCategory.RENT, 25_000, "2026-11-30", null)))
                .isInstanceOf(AppException.class)
                .satisfies(e -> assertThat(((AppException) e).getCode()).isEqualTo("REQUEST_ID_REUSED"));
    }

    @Test
    void validation() {
        String id = UUID.randomUUID().toString();
        assertThatThrownBy(() -> service.create(request(id, ExpenseCategory.OTHER, 100, "2026-11-01", "  ")))
                .isInstanceOf(FieldValidationException.class).satisfies(e -> assertThat(fieldMessage(e)).contains("required for OTHER"));
        assertThatThrownBy(() -> service.create(request(id, ExpenseCategory.ADS, 100, "2026-12-06", null)))
                .isInstanceOf(FieldValidationException.class).satisfies(e -> assertThat(fieldMessage(e)).contains("future"));
        assertThatThrownBy(() -> service.create(request(id, ExpenseCategory.ADS, 100, "2019-12-31", null)))
                .isInstanceOf(FieldValidationException.class).satisfies(e -> assertThat(fieldMessage(e)).contains("2020-01-01"));
        assertThatThrownBy(() -> service.create(request(id, ExpenseCategory.ADS, 100, "15/11/2026", null)))
                .isInstanceOf(FieldValidationException.class);
        // Today in Dhaka is allowed (UTC is still on the 4th).
        assertThat(service.create(request(id, ExpenseCategory.ADS, 100, "2026-12-05", null)).created()).isTrue();
    }

    private static String fieldMessage(Throwable e) {
        return ((AppException) e).getFieldErrors().get(0).message();
    }

    private Expense stored(boolean archived) {
        Expense e = new Expense();
        e.setId(EXPENSE);
        e.setShopId(SHOP);
        e.setCategory(ExpenseCategory.ADS);
        e.setAmount(30_000);
        e.setExpenseDate(Instant.parse("2026-10-31T18:00:00Z"));
        e.setArchived(archived);
        e.setVersion(3L);
        when(repository.findByIdAndShopId(EXPENSE, SHOP)).thenReturn(Optional.of(e));
        return e;
    }

    @Test
    void editingAnArchivedExpenseIs409() {
        stored(true);
        assertThatThrownBy(() -> service.update(EXPENSE, new UpdateExpenseRequest(null, 1L, null, null, 3L)))
                .isInstanceOf(AppException.class)
                .satisfies(e -> assertThat(((AppException) e).getCode()).isEqualTo("EXPENSE_ARCHIVED"));
    }

    @Test
    void aStaleVersionIsAConcurrentModification() {
        stored(false);
        when(queryRepository.updateIfCurrent(eq(SHOP), eq(EXPENSE), anyLong(), any())).thenReturn(false);
        assertThatThrownBy(() -> service.update(EXPENSE, new UpdateExpenseRequest(null, 1L, null, null, 2L)))
                .isInstanceOf(OptimisticLockingFailureException.class);
        verify(events, never()).publishEvent(any(Object.class));
    }

    @Test
    void anEditWithoutChangesWritesNothing() {
        stored(false);
        service.update(EXPENSE, new UpdateExpenseRequest(ExpenseCategory.ADS, 30_000L, "2026-11-01", null, 3L));
        verify(queryRepository, never()).updateIfCurrent(any(), any(), anyLong(), any());
    }

    @Test
    void archiveTwiceChangesNothingTheSecondTime() {
        stored(false);
        when(queryRepository.archiveIfActive(eq(SHOP), eq(EXPENSE), any())).thenReturn(true, false);
        service.archive(EXPENSE);
        service.archive(EXPENSE);
        verify(events).publishEvent(new ExpenseChangedEvent(SHOP)); // only once
    }

    @Test
    void anotherShopsOrAMalformedIdIsNotFound() {
        when(repository.findByIdAndShopId(EXPENSE, SHOP)).thenReturn(Optional.empty());
        for (String id : new String[] {EXPENSE, "not-an-id"}) {
            assertThatThrownBy(() -> service.get(id)).isInstanceOf(AppException.class)
                    .satisfies(e -> assertThat(((AppException) e).getCode()).isEqualTo("NOT_FOUND"));
        }
    }
}
