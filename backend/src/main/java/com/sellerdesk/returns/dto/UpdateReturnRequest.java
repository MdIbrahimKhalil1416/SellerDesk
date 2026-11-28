package com.sellerdesk.returns.dto;

import com.sellerdesk.returns.model.ReturnReason;
import com.sellerdesk.returns.service.ReturnRules;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code PATCH /returns/{id}}: only the fields sent change. {@code notes: ""} clears the
 * notes. Not possible once {@code CLOSED}.
 *
 * @param version the version the form loaded; a stale one → 409 CONCURRENT_MODIFICATION
 */
public record UpdateReturnRequest(
        ReturnReason reason,
        @Size(max = ReturnRules.MAX_NOTES) String notes,
        @Min(0) @Max(ReturnRules.MAX_LOSS) Long returnShippingLoss,
        @NotNull Long version) {
}
