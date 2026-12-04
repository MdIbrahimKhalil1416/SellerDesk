package com.sellerdesk.returns.service;

import com.sellerdesk.auth.model.User;
import com.sellerdesk.auth.service.UserService;
import com.sellerdesk.common.dto.PageResponse;
import com.sellerdesk.common.error.ApiError;
import com.sellerdesk.common.error.FieldValidationException;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.common.transaction.TransactionRunner;
import com.sellerdesk.courier.model.ShipmentStatus;
import com.sellerdesk.courier.service.ShipmentReads;
import com.sellerdesk.courier.service.ShipmentReads.ShipmentFacts;
import com.sellerdesk.inventory.service.InventoryService;
import com.sellerdesk.inventory.service.OrderRef;
import com.sellerdesk.inventory.service.StockLine;
import com.sellerdesk.order.model.OrderStatus;
import com.sellerdesk.realtime.model.RealtimeEvent;
import com.sellerdesk.realtime.model.RealtimeEventType;
import com.sellerdesk.order.service.OrderAction;
import com.sellerdesk.order.service.OrderErrors;
import com.sellerdesk.order.service.OrderForReturn;
import com.sellerdesk.order.service.OrderRules;
import com.sellerdesk.order.service.OrderService;
import com.sellerdesk.order.service.ReturnClaim;
import com.sellerdesk.order.service.ReturnHandler;
import com.sellerdesk.returns.dto.CloseReturnRequest;
import com.sellerdesk.returns.dto.CreateReturnRequest;
import com.sellerdesk.returns.dto.ReceiveReturnRequest;
import com.sellerdesk.returns.dto.ReturnResponse;
import com.sellerdesk.returns.dto.ReturnSummary;
import com.sellerdesk.returns.dto.UpdateReturnRequest;
import com.sellerdesk.returns.model.ReturnItem;
import com.sellerdesk.returns.model.ReturnKind;
import com.sellerdesk.returns.model.ReturnReason;
import com.sellerdesk.returns.model.ReturnRecord;
import com.sellerdesk.returns.model.ReturnSource;
import com.sellerdesk.returns.model.ReturnStatus;
import com.sellerdesk.returns.repository.ReturnQueryRepository;
import com.sellerdesk.returns.repository.ReturnRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.types.ObjectId;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

/**
 * Returns (docs/modules/RETURNS.md).
 *
 * <p><b>Rules every method follows</b>
 * <ol>
 *   <li>The shop is always {@link CurrentUser#shopId()}: the JWT, or (courier event, sweep) our own
 *       shipment record via {@code SystemActorScope}. Another shop's return or order is 404.</li>
 *   <li>The order changes only through {@link OrderService}, stock only through
 *       {@link InventoryService}, both <b>inside the same transaction</b> as the return write.</li>
 *   <li>Units go back on the shelf exactly once: at {@code RECEIVED}, and only if the return was
 *       still {@code EXPECTED} (conditional update). A second receive changes nothing.</li>
 *   <li>Only {@code RESTOCKABLE} units are restocked; damaged and missing units are only recorded.</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReturnService implements ReturnHandler {

    private final ReturnRepository repository;
    private final ReturnQueryRepository queryRepository;
    private final ReturnMapper mapper;
    private final OrderService orderService;
    private final InventoryService inventoryService;
    private final ShipmentReads shipmentReads;
    private final UserService userService;
    private final CurrentUser currentUser;
    private final TransactionRunner transactionRunner;
    private final Clock clock;
    /** {@link ReturnReceivedEvent} after a receive commits (notifications). */
    private final ApplicationEventPublisher events;

    /** @param created false when the same {@code requestId} was sent before (the first return is returned) */
    public record CreateResult(ReturnResponse response, boolean created) {
    }

    // ==== Read ===========================================================================

    public ReturnResponse get(String returnId) {
        return mapper.toResponse(load(currentUser.shopId(), returnId));
    }

    /** All returns of one order, newest first. Unknown or another shop's order → 404. */
    public List<ReturnSummary> forOrder(String orderId) {
        OrderForReturn order = orderService.forReturn(orderId);
        return repository.findByShopIdAndOrderIdOrderByCreatedAtDesc(currentUser.shopId(), order.orderId()).stream()
                .map(ReturnMapper::toSummary)
                .toList();
    }

    /**
     * @param statuses any of these
     * @param from     Dhaka day {@code YYYY-MM-DD}, inclusive
     * @param to       Dhaka day, inclusive
     * @param q        order number ({@code SD-1042}, {@code 1042}) or customer phone (any format)
     */
    public PageResponse<ReturnSummary> list(List<String> statuses, String reason, String kind, String source,
                                            String from, String to, String q, int page, int size) {
        Instant fromInstant = OrderRules.startOfDay(from, "from");
        Instant toExclusive = OrderRules.endOfDay(to, "to");
        if (fromInstant != null && toExclusive != null && !fromInstant.isBefore(toExclusive)) {
            throw new FieldValidationException("from", "must not be after to");
        }
        Set<ReturnStatus> statusSet = EnumSet.noneOf(ReturnStatus.class);
        if (statuses != null) {
            for (String s : statuses) {
                if (ReturnRules.text(s) != null) {
                    statusSet.add(parseEnum(ReturnStatus.class, s, "status"));
                }
            }
        }
        OrderRules.Search search = OrderRules.parseSearch(q);
        ReturnQueryRepository.ListResult result = queryRepository.list(currentUser.shopId(),
                new ReturnQueryRepository.ListFilter(statusSet, parseEnum(ReturnReason.class, reason, "reason"),
                        parseEnum(ReturnKind.class, kind, "kind"), parseEnum(ReturnSource.class, source, "source"),
                        fromInstant, toExclusive, search == null ? null : search.orderNumber(),
                        search == null ? null : search.phone(), page, size));
        return PageResponse.of(result.content().stream().map(ReturnMapper::toSummary).toList(), page, size,
                result.totalElements());
    }

    // ==== Create (manual) ================================================================

    /**
     * Staff create a return for a {@code DELIVERED} order (customer sends items back) or a
     * {@code SHIPPED} order (parcel came back, courier typed by hand) (docs/modules/RETURNS.md §4b).
     * A repeated {@code requestId} returns the first return.
     */
    public CreateResult create(String orderId, CreateReturnRequest request) {
        String shopId = currentUser.shopId();
        String notes = ReturnRules.text(request.notes());
        ReturnRules.requireNotesForOther(request.reason(), notes);
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < request.items().size(); i++) {
            if (!seen.add(request.items().get(i).variantId())) {
                throw new FieldValidationException("items[" + i + "].variantId", "is listed twice");
            }
        }
        String requestKey = request.requestId().toLowerCase(Locale.ROOT);
        Optional<ReturnRecord> earlier = repository.findByShopIdAndRequestId(shopId, requestKey);
        if (earlier.isPresent()) {
            return replay(earlier.get(), orderId, request);
        }

        OrderForReturn order = orderService.forReturn(orderId);
        if (order.status() != OrderStatus.SHIPPED && order.status() != OrderStatus.DELIVERED) {
            throw OrderErrors.notReturnable(order.status());
        }
        List<ApiError.FieldError> unknown = new ArrayList<>();
        List<ReturnClaim> claims = new ArrayList<>();
        for (int i = 0; i < request.items().size(); i++) {
            CreateReturnRequest.Line line = request.items().get(i);
            if (order.item(line.variantId()).isEmpty()) {
                unknown.add(new ApiError.FieldError("items[" + i + "].variantId", "is not in this order"));
            }
            claims.add(new ReturnClaim(line.variantId(), line.quantity(), "items[" + i + "].quantity"));
        }
        if (!unknown.isEmpty()) {
            throw ReturnErrors.variantNotInOrder(unknown);
        }

        ShipmentFacts returnedShipment = null;
        if (order.status() == OrderStatus.SHIPPED) {
            Optional<ShipmentFacts> latest = shipmentReads.latestForOrder(order.orderId());
            if (latest.isPresent() && latest.get().active()) {
                throw ReturnErrors.shipmentActive();
            }
            returnedShipment = latest.filter(s -> s.status() == ShipmentStatus.RETURNED)
                    .filter(s -> !repository.existsByShopIdAndShipmentId(shopId, s.shipmentId()))
                    .orElse(null);
        }
        Long loss = request.returnShippingLoss() != null ? request.returnShippingLoss()
                : returnedShipment == null ? null : returnedShipment.returnFee();
        String shipmentId = returnedShipment == null ? null : returnedShipment.shipmentId();
        Actor actor = actor(shopId);
        try {
            ReturnRecord saved = transactionRunner.run(() -> {
                ReturnClaim.Result claim = orderService.applyReturnCreated(order.orderId(), claims,
                        ReturnRules.historyNote(request.reason(), notes), null);
                ReturnRecord r = newRecord(shopId, order, claims, kindOf(claim), ReturnSource.MANUAL, request.reason(),
                        ReturnStatus.EXPECTED, actor);
                r.setShipmentId(shipmentId);
                r.setReturnShippingLoss(loss);
                r.setNotes(notes);
                r.setRequestId(requestKey);
                ReturnRecord inserted = repository.insert(r);
                publishChanged(shopId, inserted.getId());
                return inserted;
            });
            return new CreateResult(mapper.toResponse(saved), true);
        } catch (DuplicateKeyException e) {
            // A parallel request with the same requestId committed first; the unique index stopped us.
            ReturnRecord winner = repository.findByShopIdAndRequestId(shopId, requestKey).orElseThrow(() -> e);
            return replay(winner, orderId, request);
        }
    }

    /** Same {@code requestId} again: the same return if the request is the same, else 409. */
    private CreateResult replay(ReturnRecord earlier, String orderId, CreateReturnRequest request) {
        boolean same = earlier.getOrderId().equals(orderId) && earlier.getReason() == request.reason()
                && earlier.getItems().size() == request.items().size();
        for (int i = 0; same && i < request.items().size(); i++) {
            CreateReturnRequest.Line line = request.items().get(i);
            ReturnItem stored = earlier.getItems().get(i);
            same = stored.getVariantId().equals(line.variantId()) && stored.getExpectedQuantity() == line.quantity();
        }
        if (!same) {
            throw ReturnErrors.requestIdReused();
        }
        return new CreateResult(mapper.toResponse(earlier), false);
    }

    // ==== Create (courier RETURNED) ======================================================

    /**
     * The courier brought a whole parcel back (docs/modules/RETURNS.md §4a): an {@code EXPECTED}
     * return of every remaining unit, and the order becomes {@code RETURNED}. Called by the
     * after-commit listener and the sweep, inside {@code SystemActorScope} for the shipment's shop.
     *
     * <p>Runs in a <b>new</b> transaction (it is started from an after-commit listener). Safe to
     * call any number of times: a shipment that already has a return, an order that is no longer
     * {@code SHIPPED} (returned by hand), or a shipment that is not {@code RETURNED} → nothing happens.
     *
     * @return the new return's id, or empty if nothing was created
     */
    public Optional<String> createFromShipment(String shipmentId) {
        String shopId = currentUser.shopId();
        Actor actor = actor(shopId);
        try {
            return transactionRunner.runNew(() -> {
                if (repository.existsByShopIdAndShipmentId(shopId, shipmentId)) {
                    return Optional.<String>empty();
                }
                ShipmentFacts shipment = shipmentReads.find(shipmentId).orElse(null);
                if (shipment == null || shipment.status() != ShipmentStatus.RETURNED) {
                    return Optional.<String>empty();
                }
                OrderForReturn order = orderService.forReturn(shipment.orderId());
                if (order.status() != OrderStatus.SHIPPED) {
                    log.warn("Shipment {} was returned, but order {} is {}: no return created", shipmentId,
                            order.orderNumber(), order.status());
                    return Optional.<String>empty();
                }
                List<ReturnClaim> claims = remaining(order);
                if (claims.isEmpty()) {
                    return Optional.<String>empty();
                }
                ReturnClaim.Result claim = orderService.applyReturnCreated(order.orderId(), claims,
                        "Returned by courier", null);
                ReturnRecord r = newRecord(shopId, order, claims, kindOf(claim), ReturnSource.COURIER,
                        ReturnReason.CUSTOMER_REFUSED, ReturnStatus.EXPECTED, actor);
                r.setShipmentId(shipmentId);
                r.setReturnShippingLoss(shipment.returnFee());
                String id = repository.insert(r).getId();
                publishChanged(shopId, id);
                return Optional.of(id);
            });
        } catch (DuplicateKeyException e) {
            // The event and the sweep ran at the same moment; the unique index on shipmentId stopped one.
            return Optional.empty();
        }
    }

    // ==== Old one-step return (POST /orders/{id}/return) =================================

    @Override
    public void returnWholeOrder(String orderId, String reason, Map<String, Boolean> restock) {
        String shopId = currentUser.shopId();
        Actor actor = actor(shopId);
        transactionRunner.run(() -> {
            OrderForReturn order = orderService.forReturn(orderId);
            if (order.status() == OrderStatus.RETURNED) {
                return null; // a parallel request did it
            }
            if (order.status() != OrderStatus.SHIPPED) {
                throw OrderErrors.invalidTransition(order.status(), OrderAction.RETURN);
            }
            List<ReturnClaim> claims = remaining(order);
            Optional<ShipmentFacts> returnedShipment = shipmentReads.latestForOrder(orderId)
                    .filter(s -> s.status() == ShipmentStatus.RETURNED)
                    .filter(s -> !repository.existsByShopIdAndShipmentId(shopId, s.shipmentId()));
            ReturnClaim.Result claim = orderService.applyReturnCreated(orderId, claims, reason, restock);

            ReturnRecord r = newRecord(shopId, order, claims, kindOf(claim), ReturnSource.MANUAL, ReturnReason.OTHER,
                    ReturnStatus.RECEIVED, actor);
            r.setId(new ObjectId().toHexString());
            r.setNotes(reason);
            returnedShipment.ifPresent(s -> {
                r.setShipmentId(s.shipmentId());
                r.setReturnShippingLoss(s.returnFee());
            });
            List<StockLine> restockLines = new ArrayList<>();
            for (ReturnItem item : r.getItems()) {
                boolean back = restock.getOrDefault(item.getVariantId(), Boolean.TRUE);
                item.setRestockableQuantity(back ? item.getExpectedQuantity() : 0);
                item.setDamagedQuantity(back ? 0 : item.getExpectedQuantity());
                item.setMissingQuantity(0);
                if (back) {
                    restockLines.add(new StockLine(item.getVariantId(), item.getExpectedQuantity()));
                }
            }
            r.setReceivedBy(actor.id());
            r.setReceivedByName(actor.name());
            r.setReceivedAt(Instant.now(clock));
            ReturnRecord saved = repository.insert(r);
            if (!restockLines.isEmpty()) {
                inventoryService.restockReturn(restockLines, new OrderRef(order.orderId(), order.orderNumber()),
                        saved.getId());
            }
            publishReceived(shopId, saved.getId(), order.orderId(), order.orderNumber(), saved.getItems());
            return null;
        });
    }

    // ==== Receive ========================================================================

    /**
     * Staff opened the parcel (docs/modules/RETURNS.md §5). One transaction:
     * <ol>
     *   <li>already {@code RECEIVED} → returned unchanged (a retried click restocks nothing);
     *       {@code CLOSED} → 409;</li>
     *   <li>update the return <b>only if it is still {@code EXPECTED}</b> (a parallel receive
     *       conflicts here, is retried, and then stops at step 1);</li>
     *   <li>{@link InventoryService#restockReturn} for the restockable units only.</li>
     * </ol>
     */
    public ReturnResponse receive(String returnId, ReceiveReturnRequest request) {
        String shopId = currentUser.shopId();
        ReturnRecord current = load(shopId, returnId);
        Map<String, ReceiveReturnRequest.Line> lines = validateReceive(current, request);
        String notes = ReturnRules.text(request.notes());
        Actor actor = actor(shopId);

        transactionRunner.run(() -> {
            ReturnRecord r = load(shopId, returnId);
            if (r.getStatus() == ReturnStatus.RECEIVED) {
                return null;
            }
            if (!ReturnRules.canReceive(r.getStatus())) {
                throw ReturnErrors.invalidStatus(r.getStatus(), "receive");
            }
            List<ReturnItem> items = new ArrayList<>();
            List<StockLine> restockLines = new ArrayList<>();
            for (ReturnItem stored : r.getItems()) {
                ReceiveReturnRequest.Line line = lines.get(stored.getVariantId());
                ReturnItem item = stored.copy();
                item.setRestockableQuantity(line.restockable());
                item.setDamagedQuantity(line.damaged());
                item.setMissingQuantity(stored.getExpectedQuantity() - line.restockable() - line.damaged());
                items.add(item);
                if (line.restockable() > 0) {
                    restockLines.add(new StockLine(item.getVariantId(), line.restockable()));
                }
            }
            Instant now = Instant.now(clock);
            Update update = new Update()
                    .set("status", ReturnStatus.RECEIVED)
                    .set("items", items)
                    .set("receivedBy", new ObjectId(actor.id()))
                    .set("receivedByName", actor.name())
                    .set("receivedAt", now)
                    .set("updatedAt", now);
            if (notes != null) {
                update.set("notes", notes);
            }
            if (request.returnShippingLoss() != null) {
                update.set("returnShippingLoss", request.returnShippingLoss());
            }
            if (!queryRepository.updateIf(shopId, returnId, List.of(ReturnStatus.EXPECTED), null, update)) {
                // Inside the transaction we just read it; a parallel change is a write conflict (retried).
                throw ReturnErrors.staleVersion();
            }
            if (!restockLines.isEmpty()) {
                inventoryService.restockReturn(restockLines, new OrderRef(r.getOrderId(), r.getOrderNumber()), returnId);
            }
            publishReceived(shopId, returnId, r.getOrderId(), r.getOrderNumber(), items);
            return null;
        });
        return mapper.toResponse(load(shopId, returnId));
    }

    /**
     * Every item of the return exactly once, nothing else; {@code restockable + damaged ≤ expected}.
     * Expected quantities never change after create, so checking against a fresh read is enough.
     */
    private static Map<String, ReceiveReturnRequest.Line> validateReceive(ReturnRecord r, ReceiveReturnRequest request) {
        Map<String, ReturnItem> items = new HashMap<>();
        r.getItems().forEach(i -> items.put(i.getVariantId(), i));
        Map<String, ReceiveReturnRequest.Line> lines = new HashMap<>();
        for (int i = 0; i < request.items().size(); i++) {
            ReceiveReturnRequest.Line line = request.items().get(i);
            ReturnItem item = items.get(line.variantId());
            if (item == null) {
                throw new FieldValidationException("items[" + i + "].variantId", "is not in this return");
            }
            if (lines.put(line.variantId(), line) != null) {
                throw new FieldValidationException("items[" + i + "].variantId", "is listed twice");
            }
            if (line.restockable() + line.damaged() > item.getExpectedQuantity()) {
                throw new FieldValidationException("items[" + i + "].restockable", item.getSku()
                        + ": restockable + damaged must not exceed the " + item.getExpectedQuantity() + " expected");
            }
        }
        if (lines.size() != items.size()) {
            String missing = r.getItems().stream().filter(i -> !lines.containsKey(i.getVariantId()))
                    .map(ReturnItem::getSku).findFirst().orElse("");
            throw new FieldValidationException("items", "must list every item of the return (missing " + missing + ")");
        }
        return lines;
    }

    // ==== Close ==========================================================================

    /**
     * Final step: the money side is settled. From {@code RECEIVED}, or from {@code EXPECTED} when the
     * parcel never arrived (then {@code notes} is required; nothing is restocked and the units stay
     * returned). The loss must be known. Already {@code CLOSED} → returned unchanged.
     */
    public ReturnResponse close(String returnId, CloseReturnRequest request) {
        String shopId = currentUser.shopId();
        CloseReturnRequest body = request == null ? new CloseReturnRequest(null, null) : request;
        ReturnRecord r = load(shopId, returnId);
        if (r.getStatus() == ReturnStatus.CLOSED) {
            return mapper.toResponse(r);
        }
        String notes = ReturnRules.text(body.notes());
        if (r.getStatus() == ReturnStatus.EXPECTED && notes == null) {
            throw new FieldValidationException("notes", "is required to close a return that was never received");
        }
        Long loss = body.returnShippingLoss() != null ? body.returnShippingLoss() : r.getReturnShippingLoss();
        if (loss == null) {
            throw ReturnErrors.lossRequired();
        }
        Actor actor = actor(shopId);
        Instant now = Instant.now(clock);
        Update update = new Update()
                .set("status", ReturnStatus.CLOSED)
                .set("returnShippingLoss", loss)
                .set("closedBy", new ObjectId(actor.id()))
                .set("closedByName", actor.name())
                .set("closedAt", now)
                .set("updatedAt", now);
        if (notes != null) {
            update.set("notes", notes);
        }
        if (!queryRepository.updateIf(shopId, returnId, List.of(r.getStatus()), null, update)) {
            ReturnRecord now2 = load(shopId, returnId);
            if (now2.getStatus() == ReturnStatus.CLOSED) {
                return mapper.toResponse(now2);
            }
            throw ReturnErrors.staleVersion();
        }
        publishChanged(shopId, returnId);
        return mapper.toResponse(load(shopId, returnId));
    }

    // ==== Edit ===========================================================================

    /** Reason, notes and loss, until {@code CLOSED}. Only the fields sent change. */
    public ReturnResponse update(String returnId, UpdateReturnRequest request) {
        String shopId = currentUser.shopId();
        ReturnRecord r = load(shopId, returnId);
        if (!ReturnRules.canEdit(r.getStatus())) {
            throw ReturnErrors.invalidStatus(r.getStatus(), "edit");
        }
        ReturnReason reason = request.reason() != null ? request.reason() : r.getReason();
        String notes = request.notes() != null ? ReturnRules.text(request.notes()) : r.getNotes();
        ReturnRules.requireNotesForOther(reason, notes);

        Update update = new Update();
        boolean changed = false;
        if (reason != r.getReason()) {
            update.set("reason", reason);
            changed = true;
        }
        if (!Objects.equals(notes, r.getNotes())) {
            if (notes == null) {
                update.unset("notes");
            } else {
                update.set("notes", notes);
            }
            changed = true;
        }
        if (request.returnShippingLoss() != null && !request.returnShippingLoss().equals(r.getReturnShippingLoss())) {
            update.set("returnShippingLoss", request.returnShippingLoss());
            changed = true;
        }
        if (!changed && Objects.equals(r.getVersion(), request.version())) {
            return mapper.toResponse(r);
        }
        update.set("updatedAt", Instant.now(clock));
        if (!queryRepository.updateIf(shopId, returnId, List.of(ReturnStatus.EXPECTED, ReturnStatus.RECEIVED),
                request.version(), update)) {
            ReturnRecord now = load(shopId, returnId);
            throw ReturnRules.canEdit(now.getStatus()) ? ReturnErrors.staleVersion()
                    : ReturnErrors.invalidStatus(now.getStatus(), "edit");
        }
        publishChanged(shopId, returnId);
        return mapper.toResponse(load(shopId, returnId));
    }

    // ==== Helpers ========================================================================

    /** Delivered to listeners only if the surrounding transaction commits. */
    private void publishReceived(String shopId, String returnId, String orderId, String orderNumber, List<ReturnItem> items) {
        int restockable = items.stream().mapToInt(i -> i.getRestockableQuantity() == null ? 0 : i.getRestockableQuantity()).sum();
        int damaged = items.stream().mapToInt(i -> i.getDamagedQuantity() == null ? 0 : i.getDamagedQuantity()).sum();
        int missing = items.stream().mapToInt(i -> i.getMissingQuantity() == null ? 0 : i.getMissingQuantity()).sum();
        events.publishEvent(new ReturnReceivedEvent(shopId, returnId, orderId, orderNumber, restockable, damaged, missing));
        publishChanged(shopId, returnId);
    }

    /** Live-update signal (docs/modules/REALTIME.md §4); sent after commit only. */
    private void publishChanged(String shopId, String returnId) {
        events.publishEvent(new RealtimeEvent(shopId, RealtimeEventType.RETURN_CHANGED, returnId));
    }

    private record Actor(String id, String name) {
    }

    private Actor actor(String shopId) {
        String userId = currentUser.userId();
        var system = currentUser.systemActor();
        String name = system.isPresent() ? system.get().name()
                : userService.findInShop(userId, shopId).map(User::getName).orElse("Unknown user");
        return new Actor(userId, name);
    }

    private ReturnRecord load(String shopId, String returnId) {
        if (returnId == null || !ObjectId.isValid(returnId)) {
            throw ReturnErrors.returnNotFound();
        }
        return repository.findByIdAndShopId(returnId, shopId).orElseThrow(ReturnErrors::returnNotFound);
    }

    /** Every unit of the order that can still be returned (a whole parcel came back). */
    private static List<ReturnClaim> remaining(OrderForReturn order) {
        List<ReturnClaim> claims = new ArrayList<>();
        for (int i = 0; i < order.items().size(); i++) {
            OrderForReturn.Item item = order.items().get(i);
            if (item.returnableQuantity() > 0) {
                claims.add(new ReturnClaim(item.variantId(), item.returnableQuantity(), "items[" + i + "].quantity"));
            }
        }
        return claims;
    }

    private static ReturnKind kindOf(ReturnClaim.Result claim) {
        return claim.orderStatusBefore() == OrderStatus.SHIPPED ? ReturnKind.RTO : ReturnKind.AFTER_DELIVERY;
    }

    private ReturnRecord newRecord(String shopId, OrderForReturn order, List<ReturnClaim> claims, ReturnKind kind,
                                   ReturnSource source, ReturnReason reason, ReturnStatus status, Actor actor) {
        ReturnRecord r = new ReturnRecord();
        r.setShopId(shopId);
        r.setOrderId(order.orderId());
        r.setOrderNumber(order.orderNumber());
        r.setOrderNumberValue(order.number());
        r.setCustomerId(order.customerId());
        r.setCustomerName(order.customerName());
        r.setCustomerPhone(order.customerPhone());
        r.setKind(kind);
        r.setSource(source);
        r.setStatus(status);
        r.setReason(reason);
        List<ReturnItem> items = new ArrayList<>();
        for (ReturnClaim claim : claims) {
            OrderForReturn.Item o = order.item(claim.variantId()).orElseThrow();
            ReturnItem item = new ReturnItem();
            item.setProductId(o.productId());
            item.setVariantId(o.variantId());
            item.setSku(o.sku());
            item.setProductName(o.productName());
            item.setVariantName(o.variantName());
            item.setUnitPrice(o.unitPrice());
            item.setUnitCost(o.unitCost());
            item.setExpectedQuantity(claim.quantity());
            items.add(item);
        }
        r.setItems(items);
        r.setCreatedBy(actor.id());
        r.setCreatedByName(actor.name());
        return r;
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String value, String field) {
        String text = ReturnRules.text(value);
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
