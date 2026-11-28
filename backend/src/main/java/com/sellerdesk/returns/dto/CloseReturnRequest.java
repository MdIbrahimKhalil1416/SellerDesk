package com.sellerdesk.returns.dto;

import com.sellerdesk.returns.service.ReturnRules;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/**
 * Body of {@code POST /returns/{id}/close}. The loss must be known (sent here or earlier).
 * Closing a return that was never received (lost parcel, created by mistake) needs {@code notes}.
 */
public record CloseReturnRequest(
        @Min(0) @Max(ReturnRules.MAX_LOSS) Long returnShippingLoss,
        @Size(max = ReturnRules.MAX_NOTES) String notes) {
}
