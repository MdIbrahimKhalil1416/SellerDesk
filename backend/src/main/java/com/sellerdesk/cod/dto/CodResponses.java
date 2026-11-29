package com.sellerdesk.cod.dto;

import com.sellerdesk.cod.model.PaymentMethod;
import com.sellerdesk.cod.model.SettlementStatus;
import com.sellerdesk.courier.model.CourierCode;
import com.sellerdesk.courier.model.ShipmentStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Response bodies of the COD endpoints (docs/modules/COD.md §5). All money is integer poisha. */
public final class CodResponses {

    private CodResponses() {
    }

    /** A finished courier shipment as COD sees it. {@code expectedPayout} is signed; {@code null} = fees missing. */
    public record CodShipment(String shipmentId, String orderId, String orderNumber, String trackingCode,
                              CourierCode provider, ShipmentStatus outcome, long codAmount, Long collectedAmount,
                              boolean codMismatch, Long courierCharge, Long codFee, Long returnFee, Long expectedPayout,
                              Instant finishedAt, String settlementId) {
    }

    public enum Action {
        RECORD_PAYMENT, DISPUTE, RESOLVE, VOID
    }

    public record Actor(String id, String name) {
    }

    public record Item(String shipmentId, String orderId, String orderNumber, String trackingCode, ShipmentStatus outcome,
                       long codAmount, Long collectedAmount, Long courierCharge, Long codFee, Long returnFee,
                       long expectedPayout, Instant finishedAt) {
    }

    public record PaymentResponse(long amount, Instant receivedAt, PaymentMethod method, String reference,
                                  Actor recordedBy, Instant recordedAt) {
    }

    /**
     * @param difference     {@code receivedAmount − expectedAmount}; negative = the courier paid less
     * @param items          for a {@code VOID} settlement: the items it held
     * @param allowedActions what the current user may do now (status and permissions)
     */
    public record Settlement(String id, @Schema(example = "STL-12") String number, CourierCode provider,
                             LocalDate periodFrom, LocalDate periodTo, String providerReference, List<Item> items,
                             long expectedAmount, long receivedAmount, long difference, SettlementStatus status,
                             String disputeReason, String voidReason, String notes, List<PaymentResponse> payments,
                             List<Action> allowedActions, Actor createdBy, Instant receivedAt, long version,
                             Instant createdAt, Instant updatedAt) {
    }

    public record SettlementSummary(String id, String number, CourierCode provider, LocalDate periodFrom,
                                    LocalDate periodTo, int itemCount, long expectedAmount, long receivedAmount,
                                    long difference, SettlementStatus status, Instant createdAt) {
    }

    /**
     * Per courier: what it still owes.
     *
     * @param unsettledExpected       Σ expected payout of finished shipments in no settlement
     * @param openSettlementShortfall Σ (expected − received) of settlements not yet SETTLED (VOID never counts)
     * @param outstanding             the two together
     */
    public record Outstanding(CourierCode provider, long unsettledCount, long unsettledExpected,
                              long openSettlementCount, long openSettlementShortfall, long outstanding) {
    }
}
