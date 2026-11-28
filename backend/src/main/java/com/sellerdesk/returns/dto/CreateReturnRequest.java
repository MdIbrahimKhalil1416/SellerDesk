package com.sellerdesk.returns.dto;

import com.sellerdesk.order.service.OrderRules;
import com.sellerdesk.returns.model.ReturnReason;
import com.sellerdesk.returns.service.ReturnRules;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Body of {@code POST /orders/{id}/returns}: the variants and units coming back.
 *
 * @param requestId          a new UUID per form; sending the same one again returns the first return
 * @param notes              required when {@code reason = OTHER}
 * @param returnShippingLoss poisha; defaults to the courier's fee when the order's shipment was returned
 */
public record CreateReturnRequest(
        @NotNull @Pattern(regexp = OrderRules.UUID_REGEX, message = "must be a UUID") String requestId,
        @NotNull ReturnReason reason,
        @NotEmpty @Size(max = ReturnRules.MAX_ITEMS) List<@NotNull @Valid Line> items,
        @Size(max = ReturnRules.MAX_NOTES) String notes,
        @Min(0) @Max(ReturnRules.MAX_LOSS) Long returnShippingLoss) {

    public record Line(
            @NotBlank @Size(max = 24) String variantId,
            @Schema(example = "1") @NotNull @Min(1) @Max(OrderRules.MAX_QUANTITY) Integer quantity) {
    }
}
