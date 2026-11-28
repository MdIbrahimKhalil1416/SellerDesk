package com.sellerdesk.returns.dto;

import com.sellerdesk.order.service.OrderRules;
import com.sellerdesk.returns.service.ReturnRules;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * Body of {@code POST /returns/{id}/receive}: the condition of every item, after opening the parcel.
 * Every item of the return must be listed exactly once, so staff look at each one. Units that are
 * neither restockable nor damaged are recorded as missing.
 */
public record ReceiveReturnRequest(
        @NotEmpty @Size(max = ReturnRules.MAX_ITEMS) List<@NotNull @Valid Line> items,
        @Size(max = ReturnRules.MAX_NOTES) String notes,
        @Min(0) @Max(ReturnRules.MAX_LOSS) Long returnShippingLoss) {

    /**
     * @param restockable units that go back on the shelf
     * @param damaged     units recorded but never restocked
     */
    public record Line(
            @NotBlank @Size(max = 24) String variantId,
            @NotNull @Min(0) @Max(OrderRules.MAX_QUANTITY) Integer restockable,
            @NotNull @Min(0) @Max(OrderRules.MAX_QUANTITY) Integer damaged) {
    }
}
