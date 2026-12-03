package com.sellerdesk.cod.service;

import com.sellerdesk.audit.service.AuditAction;
import com.sellerdesk.audit.service.Audited;
import com.sellerdesk.auth.model.User;
import com.sellerdesk.auth.service.UserService;
import com.sellerdesk.cod.dto.CodRequests;
import com.sellerdesk.cod.dto.CodResponses;
import com.sellerdesk.cod.model.Payment;
import com.sellerdesk.cod.model.Settlement;
import com.sellerdesk.cod.model.SettlementItem;
import com.sellerdesk.cod.model.SettlementStatus;
import com.sellerdesk.cod.repository.SettlementQueryRepository;
import com.sellerdesk.cod.repository.SettlementRepository;
import com.sellerdesk.common.dto.PageResponse;
import com.sellerdesk.common.error.ApiError;
import com.sellerdesk.common.error.FieldValidationException;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.common.transaction.TransactionRunner;
import com.sellerdesk.courier.model.CourierCode;
import com.sellerdesk.courier.model.SettlementState;
import com.sellerdesk.courier.model.ShipmentStatus;
import com.sellerdesk.courier.service.CodShipments;
import com.sellerdesk.order.service.OrderRules;
import com.sellerdesk.shop.service.ShopService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.bson.types.ObjectId;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/**
 * COD reconciliation (docs/modules/COD.md).
 *
 * <p><b>Rules every method follows</b>
 * <ol>
 *   <li>The shop is always {@link CurrentUser#shopId()}. Another shop's settlement or shipment is 404.</li>
 *   <li>Money is {@code long} poisha; every total ({@code expectedAmount}, {@code receivedAmount},
 *       {@code difference}, {@code status}) is computed here by {@link SettlementMath}, never taken
 *       from the client.</li>
 *   <li>A shipment joins at most one settlement: the claim on the shipment is conditional and runs
 *       in the same transaction as the insert ({@link CodShipments#claimForSettlement}).</li>
 *   <li>After create, a settlement is only changed by conditional updates on its version.</li>
 * </ol>
 */
@Service
@RequiredArgsConstructor
public class SettlementService {

    /** A payment dated a bit ahead (clock drift on the user's phone) is fine; more is a typo. */
    private static final Duration FUTURE_TOLERANCE = Duration.ofMinutes(5);
    private static final int UPDATE_ATTEMPTS = 5;
    private static final int MAX_NOTES = 1000;

    private final SettlementRepository repository;
    private final SettlementQueryRepository queryRepository;
    private final SettlementMapper mapper;
    private final CodShipments codShipments;
    private final ShopService shopService;
    private final UserService userService;
    private final CurrentUser currentUser;
    private final TransactionRunner transactionRunner;
    private final Clock clock;
    /** {@link SettlementPaymentRecordedEvent} after each recorded payment (notifications). */
    private final ApplicationEventPublisher events;

    /** @param created false when the same {@code requestId} was sent before */
    public record CreateResult(CodResponses.Settlement settlement, boolean created) {
    }

    // ==== Shipments ======================================================================

    public PageResponse<CodResponses.CodShipment> unsettled(String provider, String outcome, String from, String to,
                                                            int page, int size) {
        Instant fromInstant = OrderRules.startOfDay(from, "from");
        Instant toExclusive = OrderRules.endOfDay(to, "to");
        requireOrdered(fromInstant, toExclusive);
        ShipmentStatus status = parseEnum(ShipmentStatus.class, outcome, "outcome");
        if (status != null && status != ShipmentStatus.DELIVERED && status != ShipmentStatus.RETURNED) {
            throw new FieldValidationException("outcome", "must be DELIVERED or RETURNED");
        }
        CodShipments.PageResult result = codShipments.unsettled(parseEnum(CourierCode.class, provider, "provider"), status,
                fromInstant, toExclusive, page, size);
        return PageResponse.of(result.content().stream().map(SettlementMapper::toShipment).toList(), page, size,
                result.totalElements());
    }

    public PageResponse<CodResponses.CodShipment> missingFees(String provider, int page, int size) {
        CodShipments.PageResult result = codShipments.missingFees(parseEnum(CourierCode.class, provider, "provider"), page, size);
        return PageResponse.of(result.content().stream().map(SettlementMapper::toShipment).toList(), page, size,
                result.totalElements());
    }

    /** Fees entered by hand (the courier did not report them). Not for a shipment in a settlement. */
    @Audited(action = AuditAction.SHIPMENT_FEES_EDITED, targetType = "SHIPMENT", targetId = "#shipmentId",
            summary = "'Shipment fees updated for ' + #result.orderNumber()",
            details = {"orderNumber=#result.orderNumber()"})
    public CodResponses.CodShipment setFees(String shipmentId, CodRequests.Fees fees) {
        if (fees.collectedAmount() == null && fees.courierCharge() == null && fees.codFee() == null && fees.returnFee() == null) {
            throw new FieldValidationException("courierCharge", "send at least one amount");
        }
        String name = actorName(currentUser.shopId(), currentUser.userId());
        return codShipments.setFees(shipmentId, new CodShipments.Fees(fees.collectedAmount(), fees.courierCharge(),
                        fees.codFee(), fees.returnFee()), name)
                .map(SettlementMapper::toShipment)
                .orElseThrow(CodErrors::shipmentNotFound);
    }

    // ==== Create =========================================================================

    /**
     * A settlement from OPEN shipments of one courier (docs/modules/COD.md §4). Steps:
     * <ol>
     *   <li>validate: ids unique; every id a shipment of this shop (else 404); each OPEN and of this
     *       provider (else 409 SHIPMENT_NOT_SETTLEABLE); the total must be positive;</li>
     *   <li>take the number (outside the transaction, like order numbers);</li>
     *   <li>one transaction: insert, then claim every shipment. Fewer claimed than asked (a parallel
     *       settlement was faster) → 409 SHIPMENT_ALREADY_SETTLED and the insert is rolled back.</li>
     * </ol>
     */
    @Audited(action = AuditAction.SETTLEMENT_CREATED, targetType = "SETTLEMENT", targetId = "#result.settlement().id()",
            condition = "#result.created()",
            summary = "'Settlement ' + #result.settlement().number() + ' created'",
            details = {"number=#result.settlement().number()", "provider=#request.provider().name()", "expectedAmount=#result.settlement().expectedAmount()"})
    public CreateResult create(CodRequests.CreateSettlement request) {
        String shopId = currentUser.shopId();
        List<String> ids = request.shipmentIds();
        if (new HashSet<>(ids).size() != ids.size()) {
            throw new FieldValidationException("shipmentIds", "must not contain the same shipment twice");
        }
        String requestKey = request.requestId().toLowerCase(Locale.ROOT);
        Optional<Settlement> earlier = repository.findByShopIdAndRequestId(shopId, requestKey);
        if (earlier.isPresent()) {
            return replay(earlier.get(), request);
        }

        Map<String, CodShipments.Row> rows = codShipments.find(ids);
        List<ApiError.FieldError> unknown = new ArrayList<>();
        List<ApiError.FieldError> notOpen = new ArrayList<>();
        for (int i = 0; i < ids.size(); i++) {
            CodShipments.Row row = rows.get(ids.get(i));
            String field = "shipmentIds[" + i + "]";
            if (row == null) {
                unknown.add(new ApiError.FieldError(field, "not found"));
            } else if (row.provider() != request.provider()) {
                notOpen.add(new ApiError.FieldError(field, row.orderNumber() + ": booked with another courier"));
            } else if (row.settlementState() != SettlementState.OPEN || row.expectedPayout() == null) {
                notOpen.add(new ApiError.FieldError(field, row.orderNumber() + (row.settlementId() != null
                        ? ": already in a settlement" : row.outcome() == ShipmentStatus.DELIVERED || row.outcome() == ShipmentStatus.RETURNED
                        ? ": the courier's fees are missing" : ": not delivered or returned yet")));
            }
        }
        if (!unknown.isEmpty()) {
            throw CodErrors.shipmentsNotFound(unknown);
        }
        if (!notOpen.isEmpty()) {
            throw CodErrors.notSettleable(notOpen);
        }

        List<SettlementItem> items = ids.stream().map(rows::get).map(SettlementService::item).toList();
        long expected = SettlementMath.expected(items);
        if (expected <= 0) {
            throw CodErrors.notPositive(expected);
        }
        LocalDate periodFrom = request.periodFrom() != null ? request.periodFrom()
                : day(items.stream().map(SettlementItem::finishedAt).filter(Objects::nonNull).min(Comparator.naturalOrder()));
        LocalDate periodTo = request.periodTo() != null ? request.periodTo()
                : day(items.stream().map(SettlementItem::finishedAt).filter(Objects::nonNull).max(Comparator.naturalOrder()));
        if (periodFrom != null && periodTo != null && periodFrom.isAfter(periodTo)) {
            throw new FieldValidationException("periodFrom", "must not be after periodTo");
        }

        long number = shopService.nextSettlementNumber();
        String userId = currentUser.userId();
        String userName = actorName(shopId, userId);
        String id = new ObjectId().toHexString();
        try {
            Settlement saved = transactionRunner.run(() -> {
                Settlement s = new Settlement();
                s.setId(id);
                s.setShopId(shopId);
                s.setNumber(number);
                s.setProvider(request.provider());
                s.setPeriodFrom(periodFrom);
                s.setPeriodTo(periodTo);
                s.setProviderReference(OrderRules.text(request.providerReference()));
                s.setItems(new ArrayList<>(items));
                s.setItemCount(items.size());
                s.setExpectedAmount(expected);
                s.setReceivedAmount(0);
                s.setDifference(SettlementMath.difference(0, expected));
                s.setStatus(SettlementStatus.PENDING);
                s.setNotes(OrderRules.text(request.notes()));
                s.setRequestId(requestKey);
                s.setCreatedBy(userId);
                s.setCreatedByName(userName);
                Settlement inserted = repository.insert(s);
                long claimed = codShipments.claimForSettlement(id, request.provider(), ids);
                if (claimed != ids.size()) {
                    throw CodErrors.alreadySettled();
                }
                return inserted;
            });
            return new CreateResult(mapper.toResponse(saved), true);
        } catch (DuplicateKeyException e) {
            // Same requestId committed in parallel → its settlement; otherwise a shipment is already
            // in another settlement (unique index on items.shipmentId).
            Optional<Settlement> winner = repository.findByShopIdAndRequestId(shopId, requestKey);
            if (winner.isPresent()) {
                return replay(winner.get(), request);
            }
            throw CodErrors.alreadySettled();
        }
    }

    private CreateResult replay(Settlement earlier, CodRequests.CreateSettlement request) {
        List<String> stored = earlier.getStatus() == SettlementStatus.VOID && earlier.getVoidedItems() != null
                ? earlier.getVoidedItems().stream().map(SettlementItem::shipmentId).toList()
                : earlier.getItems().stream().map(SettlementItem::shipmentId).toList();
        if (earlier.getProvider() != request.provider() || !stored.equals(request.shipmentIds())) {
            throw CodErrors.requestIdReused();
        }
        return new CreateResult(mapper.toResponse(earlier), false);
    }

    // ==== Payments =======================================================================

    /**
     * Money arrived. {@code receivedAmount}, {@code difference}, {@code status} and
     * {@code receivedAt} are recomputed from all payments. A repeated {@code requestId} is recorded
     * once. Two payments at the same moment: the version check lets one win, the other re-reads
     * and tries again.
     */
    @Audited(action = AuditAction.COURIER_PAYMENT_RECORDED, targetType = "SETTLEMENT", targetId = "#settlementId",
            summary = "'Payment recorded on ' + #result.number()",
            details = {"number=#result.number()", "amount=#request.amount()", "method=#request.method().name()"})
    public CodResponses.Settlement recordPayment(String settlementId, CodRequests.RecordPayment request) {
        String shopId = currentUser.shopId();
        if (request.receivedAt().isAfter(Instant.now(clock).plus(FUTURE_TOLERANCE))) {
            throw new FieldValidationException("receivedAt", "must not be in the future");
        }
        String requestKey = request.requestId().toLowerCase(Locale.ROOT);
        String userId = currentUser.userId();
        String userName = actorName(shopId, userId);
        for (int attempt = 1; ; attempt++) {
            Settlement s = load(shopId, settlementId);
            Optional<Payment> same = s.getPayments().stream().filter(p -> requestKey.equals(p.requestId())).findFirst();
            if (same.isPresent()) {
                if (same.get().amount() != request.amount() || same.get().method() != request.method()) {
                    throw CodErrors.requestIdReused();
                }
                return mapper.toResponse(s);
            }
            if (!SettlementRules.acceptsPayments(s.getStatus())) {
                throw CodErrors.closed(s.getStatus());
            }
            if (s.getPayments().size() >= SettlementMath.MAX_PAYMENTS) {
                throw new FieldValidationException("amount", "at most " + SettlementMath.MAX_PAYMENTS + " payments per settlement");
            }
            Instant now = Instant.now(clock);
            Payment payment = new Payment(request.amount(), request.receivedAt(), request.method(),
                    OrderRules.text(request.reference()), requestKey, userId, userName, now);
            List<Payment> all = new ArrayList<>(s.getPayments());
            all.add(payment);
            long received = SettlementMath.received(all);
            Instant latest = all.stream().map(Payment::receivedAt).max(Comparator.naturalOrder()).orElse(null);
            SettlementStatus status = s.getStatus() == SettlementStatus.DISPUTED ? SettlementStatus.DISPUTED
                    : SettlementMath.statusFromAmounts(true, received, s.getExpectedAmount());
            Update update = new Update()
                    .push("payments", payment)
                    .set("receivedAmount", received)
                    .set("difference", SettlementMath.difference(received, s.getExpectedAmount()))
                    .set("status", status)
                    .set("receivedAt", latest)
                    .set("updatedAt", now);
            if (queryRepository.updateIf(shopId, settlementId, s.getVersion(), SettlementRules.ACCEPTS_PAYMENTS, update)) {
                events.publishEvent(new SettlementPaymentRecordedEvent(shopId, settlementId, s.displayNumber(),
                        SettlementMath.difference(received, s.getExpectedAmount()), all.size(), status));
                return mapper.toResponse(load(shopId, settlementId));
            }
            if (attempt >= UPDATE_ATTEMPTS) {
                throw CodErrors.staleVersion();
            }
        }
    }

    // ==== Dispute, resolve, void =========================================================

    /** Someone disagrees with the courier's numbers. Already disputed → returned unchanged. */
    public CodResponses.Settlement dispute(String settlementId, String reason) {
        String shopId = currentUser.shopId();
        Settlement s = load(shopId, settlementId);
        if (s.getStatus() == SettlementStatus.DISPUTED) {
            return mapper.toResponse(s);
        }
        if (!SettlementRules.canDispute(s.getStatus())) {
            throw CodErrors.invalidStatus(s.getStatus(), "dispute");
        }
        Update update = new Update().set("status", SettlementStatus.DISPUTED)
                .set("disputeReason", OrderRules.text(reason)).set("updatedAt", Instant.now(clock));
        return write(shopId, s, SettlementRules.DISPUTABLE, update);
    }

    /** The dispute is sorted out: the status goes back to what the amounts say. */
    public CodResponses.Settlement resolve(String settlementId, String note) {
        String shopId = currentUser.shopId();
        Settlement s = load(shopId, settlementId);
        if (s.getStatus() != SettlementStatus.DISPUTED) {
            throw CodErrors.invalidStatus(s.getStatus(), "resolve");
        }
        SettlementStatus status = SettlementMath.statusFromAmounts(!s.getPayments().isEmpty(), s.getReceivedAmount(),
                s.getExpectedAmount());
        Update update = new Update().set("status", status).set("updatedAt", Instant.now(clock));
        String text = OrderRules.text(note);
        if (text != null) {
            update.set("notes", appendNote(s.getNotes(), "Dispute resolved: " + text));
        }
        return write(shopId, s, EnumSet.of(SettlementStatus.DISPUTED), update);
    }

    /**
     * Undo a settlement made by mistake: only {@code PENDING} without payments. In one
     * transaction its shipments go back to OPEN and its items move to {@code voidedItems}.
     */
    public CodResponses.Settlement voidSettlement(String settlementId, String reason) {
        String shopId = currentUser.shopId();
        Settlement s = load(shopId, settlementId);
        if (s.getStatus() == SettlementStatus.VOID) {
            return mapper.toResponse(s);
        }
        if (!SettlementRules.canVoid(s)) {
            throw CodErrors.invalidStatus(s.getStatus(), "void");
        }
        transactionRunner.run(() -> {
            Settlement current = load(shopId, settlementId);
            if (!SettlementRules.canVoid(current)) {
                throw CodErrors.invalidStatus(current.getStatus(), "void");
            }
            Update update = new Update().set("status", SettlementStatus.VOID).set("voidReason", OrderRules.text(reason))
                    .set("voidedItems", current.getItems()).set("items", List.of()).set("updatedAt", Instant.now(clock));
            if (!queryRepository.updateIf(shopId, settlementId, current.getVersion(), EnumSet.of(SettlementStatus.PENDING), update)) {
                throw CodErrors.staleVersion();
            }
            codShipments.releaseFromSettlement(settlementId);
            return null;
        });
        return mapper.toResponse(load(shopId, settlementId));
    }

    // ==== Reads ==========================================================================

    public CodResponses.Settlement get(String settlementId) {
        return mapper.toResponse(load(currentUser.shopId(), settlementId));
    }

    /** @param from Dhaka day on {@code createdAt}, inclusive; {@code to} inclusive too */
    public PageResponse<CodResponses.SettlementSummary> list(String status, String provider, String from, String to,
                                                              int page, int size) {
        Instant fromInstant = OrderRules.startOfDay(from, "from");
        Instant toExclusive = OrderRules.endOfDay(to, "to");
        requireOrdered(fromInstant, toExclusive);
        SettlementQueryRepository.ListResult result = queryRepository.list(currentUser.shopId(),
                new SettlementQueryRepository.ListFilter(parseEnum(SettlementStatus.class, status, "status"),
                        parseEnum(CourierCode.class, provider, "provider"), fromInstant, toExclusive, page, size));
        return PageResponse.of(result.content().stream().map(SettlementMapper::toSummary).toList(), page, size,
                result.totalElements());
    }

    /** Per courier: unsettled shipments plus what open settlements still lack. */
    public List<CodResponses.Outstanding> summary() {
        Map<CourierCode, long[]> sums = new EnumMap<>(CourierCode.class); // unsettledCount, unsettled, openCount, shortfall
        for (CodShipments.OpenTotal t : codShipments.openTotals()) {
            long[] v = sums.computeIfAbsent(t.provider(), p -> new long[4]);
            v[0] = t.count();
            v[1] = t.expected();
        }
        for (SettlementQueryRepository.OpenSums o : queryRepository.openSums(currentUser.shopId())) {
            long[] v = sums.computeIfAbsent(o.provider(), p -> new long[4]);
            v[2] = o.count();
            v[3] = Math.subtractExact(o.expected(), o.received());
        }
        return sums.entrySet().stream()
                .map(e -> new CodResponses.Outstanding(e.getKey(), e.getValue()[0], e.getValue()[1], e.getValue()[2],
                        e.getValue()[3], Math.addExact(e.getValue()[1], e.getValue()[3])))
                .toList();
    }

    // ==== Helpers ========================================================================

    private CodResponses.Settlement write(String shopId, Settlement s, Set<SettlementStatus> expected, Update update) {
        if (!queryRepository.updateIf(shopId, s.getId(), s.getVersion(), expected, update)) {
            throw CodErrors.staleVersion();
        }
        return mapper.toResponse(load(shopId, s.getId()));
    }

    private Settlement load(String shopId, String settlementId) {
        if (settlementId == null || !ObjectId.isValid(settlementId)) {
            throw CodErrors.settlementNotFound();
        }
        return repository.findByIdAndShopId(settlementId, shopId).orElseThrow(CodErrors::settlementNotFound);
    }

    private static SettlementItem item(CodShipments.Row r) {
        return new SettlementItem(r.shipmentId(), r.orderId(), r.orderNumber(), r.trackingCode(), r.outcome(), r.codAmount(),
                r.collectedAmount(), r.courierCharge(), r.codFee(), r.returnFee(), r.expectedPayout(), r.finishedAt());
    }

    private static LocalDate day(Optional<Instant> instant) {
        return instant.map(i -> i.atZone(OrderRules.SHOP_ZONE).toLocalDate()).orElse(null);
    }

    private static String appendNote(String existing, String add) {
        String text = existing == null ? add : existing + "\n" + add;
        return text.length() <= MAX_NOTES ? text : text.substring(text.length() - MAX_NOTES);
    }

    private static void requireOrdered(Instant from, Instant toExclusive) {
        if (from != null && toExclusive != null && !from.isBefore(toExclusive)) {
            throw new FieldValidationException("from", "must not be after to");
        }
    }

    private String actorName(String shopId, String userId) {
        var system = currentUser.systemActor();
        if (system.isPresent()) {
            return system.get().name();
        }
        return userService.findInShop(userId, shopId).map(User::getName).orElse("Unknown user");
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, String field) {
        String text = OrderRules.text(value);
        if (text == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, text);
        } catch (IllegalArgumentException e) {
            throw new FieldValidationException(field, "must be one of " + Arrays.toString(type.getEnumConstants()));
        }
    }
}
