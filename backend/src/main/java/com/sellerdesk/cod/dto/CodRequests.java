package com.sellerdesk.cod.dto;

import com.sellerdesk.cod.model.PaymentMethod;
import com.sellerdesk.cod.service.SettlementMath;
import com.sellerdesk.courier.model.CourierCode;
import com.sellerdesk.order.service.OrderRules;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Request bodies of the COD endpoints (docs/modules/COD.md §5). All money is integer poisha. */
public final class CodRequests {

    private CodRequests() {
    }

    /**
     * @param shipmentIds 1–500 finished shipments of {@code provider} that are still OPEN
     * @param periodFrom  Dhaka day; default = first {@code finishedAt} of the shipments
     */
    public record CreateSettlement(
            @NotNull @Pattern(regexp = OrderRules.UUID_REGEX, message = "must be a UUID") String requestId,
            @NotNull CourierCode provider,
            @NotEmpty @Size(max = SettlementMath.MAX_ITEMS) List<@NotBlank @Size(max = 24) String> shipmentIds,
            @Size(max = 100) String providerReference,
            LocalDate periodFrom,
            LocalDate periodTo,
            @Size(max = 1000) String notes) {
    }

    /** @param receivedAt when the money arrived; not in the future */
    public record RecordPayment(
            @NotNull @Pattern(regexp = OrderRules.UUID_REGEX, message = "must be a UUID") String requestId,
            @NotNull @Min(1) @Max(SettlementMath.MAX_PAYMENT) Long amount,
            @NotNull Instant receivedAt,
            @NotNull PaymentMethod method,
            @Size(max = 100) String reference) {
    }

    public record Reason(@NotBlank @Size(max = 500) String reason) {
    }

    public record Resolve(@Size(max = 500) String note) {
    }

    /** Manual fees for a finished shipment; at least one value. Each {@code 0–100,000,000} poisha. */
    public record Fees(
            @Min(0) @Max(SettlementMath.MAX_FEE) Long collectedAmount,
            @Min(0) @Max(SettlementMath.MAX_FEE) Long courierCharge,
            @Min(0) @Max(SettlementMath.MAX_FEE) Long codFee,
            @Min(0) @Max(SettlementMath.MAX_FEE) Long returnFee) {
    }
}
