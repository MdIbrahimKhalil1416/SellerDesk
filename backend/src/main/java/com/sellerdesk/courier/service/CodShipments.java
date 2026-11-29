package com.sellerdesk.courier.service;

import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.common.security.TenantCriteria;
import com.sellerdesk.courier.model.CourierCode;
import com.sellerdesk.courier.model.EventSource;
import com.sellerdesk.courier.model.SettlementState;
import com.sellerdesk.courier.model.Shipment;
import com.sellerdesk.courier.model.ShipmentEvent;
import com.sellerdesk.courier.model.ShipmentStatus;
import com.sellerdesk.courier.repository.ShipmentQueryRepository;
import com.sellerdesk.courier.repository.ShipmentRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * What the COD module may read and change on shipments (docs/modules/COD.md §7). {@code courier}
 * owns {@code shipments}, so the {@code cod} module goes through this class and never writes the
 * collection itself. The shop always comes from {@link CurrentUser}.
 *
 * <p>The two settlement writes ({@link #claimForSettlement}, {@link #releaseFromSettlement}) run
 * inside the caller's transaction ({@code MANDATORY}), so the settlement document and its shipments
 * change together or not at all.
 */
@Component
@RequiredArgsConstructor
public class CodShipments {

    /** Finished statuses that take part in COD reconciliation. */
    private static final List<String> FINISHED = List.of(ShipmentStatus.DELIVERED.name(), ShipmentStatus.RETURNED.name());

    private final MongoTemplate mongoTemplate;
    private final ShipmentRepository repository;
    private final ShipmentQueryRepository queryRepository;
    private final CurrentUser currentUser;
    private final Clock clock;

    /** One finished shipment as COD sees it. Money in poisha; {@code expectedPayout} is signed. */
    public record Row(String shipmentId, String orderId, String orderNumber, String trackingCode, CourierCode provider,
                      ShipmentStatus outcome, long codAmount, Long collectedAmount, boolean codMismatch,
                      Long courierCharge, Long codFee, Long returnFee, Long expectedPayout, Instant finishedAt,
                      SettlementState settlementState, String settlementId) {
    }

    public record PageResult(List<Row> content, long totalElements) {
    }

    /** Per provider: OPEN shipments and the sum of their expected payouts. */
    public record OpenTotal(CourierCode provider, long count, long expected) {
    }

    /** Values to enter by hand; {@code null} = keep what is stored. */
    public record Fees(Long collectedAmount, Long courierCharge, Long codFee, Long returnFee) {
    }

    // ==== Reads ==========================================================================

    /** Finished shipments ready for a settlement, oldest first (index {@code ..._settlementState_finishedAt}). */
    public PageResult unsettled(CourierCode provider, ShipmentStatus outcome, Instant from, Instant toExclusive,
                                int page, int size) {
        Criteria criteria = TenantCriteria.of(currentUser.shopId()).and("settlementState").is(SettlementState.OPEN.name());
        if (provider != null) {
            criteria = criteria.and("provider").is(provider.name());
        }
        if (outcome != null) {
            criteria = criteria.and("status").is(outcome.name());
        }
        if (from != null || toExclusive != null) {
            Criteria finished = criteria.and("finishedAt");
            if (from != null) {
                finished = finished.gte(from);
            }
            if (toExclusive != null) {
                finished = finished.lt(toExclusive);
            }
            criteria = finished;
        }
        return page(criteria, Sort.by(Sort.Order.asc("finishedAt"), Sort.Order.asc("_id")), page, size);
    }

    /** Finished shipments the courier reported without all fees: they need a manual entry. */
    public PageResult missingFees(CourierCode provider, int page, int size) {
        Criteria criteria = TenantCriteria.of(currentUser.shopId()).and("status").in(FINISHED)
                .and("expectedPayout").exists(false).and("settlementId").exists(false);
        if (provider != null) {
            criteria = criteria.and("provider").is(provider.name());
        }
        return page(criteria, Sort.by(Sort.Order.asc("updatedAt"), Sort.Order.asc("_id")), page, size);
    }

    /** The current shop's shipments among {@code ids}; malformed, unknown and other shops' ids are missing. */
    public Map<String, Row> find(Collection<String> ids) {
        List<ObjectId> valid = ids.stream().filter(id -> id != null && ObjectId.isValid(id)).map(ObjectId::new).toList();
        Map<String, Row> result = new LinkedHashMap<>();
        if (valid.isEmpty()) {
            return result;
        }
        Query query = new Query(TenantCriteria.of(currentUser.shopId()).and("_id").in(valid));
        query.fields().exclude("events", "recipient");
        for (Shipment s : mongoTemplate.find(query, Shipment.class)) {
            result.put(s.getId(), row(s));
        }
        return result;
    }

    public java.util.Optional<Row> find(String shipmentId) {
        return java.util.Optional.ofNullable(find(List.of(shipmentId)).get(shipmentId));
    }

    /** One sum per provider of the OPEN shipments (for the outstanding summary). */
    public List<OpenTotal> openTotals() {
        Aggregation aggregation = Aggregation.newAggregation(
                Aggregation.match(TenantCriteria.of(currentUser.shopId()).and("settlementState").is(SettlementState.OPEN.name())),
                Aggregation.group("provider").count().as("count").sum("expectedPayout").as("expected"));
        return mongoTemplate.aggregate(aggregation, "shipments", Document.class).getMappedResults().stream()
                .map(d -> new OpenTotal(CourierCode.valueOf(d.getString("_id")), number(d.get("count")), number(d.get("expected"))))
                .toList();
    }

    // ==== Writes =========================================================================

    /**
     * Fees entered by hand for a finished shipment that is not in a settlement. Recomputes the
     * expected payout; with all needed fees known the shipment becomes {@code OPEN}.
     *
     * @return the updated row, or empty if the shipment is unknown / of another shop
     * @throws com.sellerdesk.common.error.BusinessRuleException 409 SHIPMENT_LOCKED / SHIPMENT_NOT_FINISHED
     */
    public java.util.Optional<Row> setFees(String shipmentId, Fees fees, String byName) {
        String shopId = currentUser.shopId();
        if (shipmentId == null || !ObjectId.isValid(shipmentId)) {
            return java.util.Optional.empty();
        }
        Shipment s = repository.findByIdAndShopId(shipmentId, shopId).orElse(null);
        if (s == null) {
            return java.util.Optional.empty();
        }
        if (s.getSettlementId() != null) {
            throw CourierErrors.shipmentLocked();
        }
        if (s.getStatus() != ShipmentStatus.DELIVERED && s.getStatus() != ShipmentStatus.RETURNED) {
            throw CourierErrors.shipmentNotFinished(s.getStatus());
        }
        boolean delivered = s.getStatus() == ShipmentStatus.DELIVERED;
        Long collected = delivered && fees.collectedAmount() != null ? fees.collectedAmount() : s.getCollectedAmount();
        Long charge = delivered && fees.courierCharge() != null ? fees.courierCharge() : s.effectiveCourierCharge();
        Long codFee = delivered && fees.codFee() != null ? fees.codFee() : s.getCodFee();
        Long returnFee = !delivered && fees.returnFee() != null ? fees.returnFee() : s.effectiveReturnFee();
        Long payout = CodPayout.expected(s.getStatus(), s.getCodAmount(), collected, charge, codFee, returnFee);

        Instant now = Instant.now(clock);
        Update update = new Update().set("updatedAt", now);
        if (delivered) {
            setOrUnset(update, "collectedAmount", collected);
            if (collected != null) {
                update.set("codMismatch", collected != s.getCodAmount());
            }
            setOrUnset(update, "courierCharge", charge);
            setOrUnset(update, "codFee", codFee);
        } else {
            setOrUnset(update, "returnFee", returnFee);
        }
        if (s.getFinishedAt() == null) {
            update.set("finishedAt", s.getUpdatedAt() != null ? s.getUpdatedAt() : now);
        }
        if (payout != null) {
            update.set("expectedPayout", payout).set("settlementState", SettlementState.OPEN);
        } else {
            update.unset("expectedPayout").unset("settlementState");
        }
        ShipmentQueryRepository.pushEvent(update, new ShipmentEvent(now, EventSource.USER, null, null, null, null, false,
                "COD fees entered by " + byName));
        if (!queryRepository.updateIfNotInSettlement(shopId, shipmentId, s.getStatus(), update)) {
            // Claimed by a settlement (or changed) in the meantime.
            throw CourierErrors.shipmentLocked();
        }
        return find(shipmentId);
    }

    /**
     * Puts {@code ids} into a settlement: each must still be {@code OPEN} and of {@code provider}.
     * One conditional {@code updateMany}: a shipment already claimed by another settlement does not
     * match, so the caller compares the returned count with {@code ids.size()} and rolls back.
     *
     * @return how many shipments were claimed
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public long claimForSettlement(String settlementId, CourierCode provider, Collection<String> ids) {
        List<ObjectId> objectIds = ids.stream().map(ObjectId::new).toList();
        Query query = new Query(TenantCriteria.of(currentUser.shopId()).and("_id").in(objectIds)
                .and("provider").is(provider.name()).and("settlementState").is(SettlementState.OPEN.name()));
        Update update = new Update().set("settlementState", SettlementState.IN_SETTLEMENT)
                .set("settlementId", new ObjectId(settlementId)).inc("version", 1);
        return mongoTemplate.updateMulti(query, update, Shipment.class).getModifiedCount();
    }

    /** A void settlement gives its shipments back: {@code OPEN} again, no settlement id. */
    @Transactional(propagation = Propagation.MANDATORY)
    public long releaseFromSettlement(String settlementId) {
        Query query = new Query(TenantCriteria.of(currentUser.shopId()).and("settlementId").is(new ObjectId(settlementId)));
        Update update = new Update().set("settlementState", SettlementState.OPEN).unset("settlementId").inc("version", 1);
        return mongoTemplate.updateMulti(query, update, Shipment.class).getModifiedCount();
    }

    // ==== Helpers ========================================================================

    private PageResult page(Criteria criteria, Sort sort, int page, int size) {
        Query query = new Query(criteria);
        long total = mongoTemplate.count(query, Shipment.class);
        query.with(sort).skip((long) page * size).limit(size);
        query.fields().exclude("events", "recipient");
        return new PageResult(mongoTemplate.find(query, Shipment.class).stream().map(CodShipments::row).toList(), total);
    }

    static Row row(Shipment s) {
        return new Row(s.getId(), s.getOrderId(), s.getOrderNumber(), s.getTrackingCode(), s.getProvider(), s.getStatus(),
                s.getCodAmount(), s.getCollectedAmount(), Boolean.TRUE.equals(s.getCodMismatch()),
                s.effectiveCourierCharge(), s.getCodFee(), s.effectiveReturnFee(), s.getExpectedPayout(),
                s.getFinishedAt(), s.getSettlementState(), s.getSettlementId());
    }

    private static void setOrUnset(Update update, String field, Long value) {
        if (value == null) {
            update.unset(field);
        } else {
            update.set(field, value);
        }
    }

    private static long number(Object value) {
        return value instanceof Number n ? n.longValue() : 0L;
    }
}
