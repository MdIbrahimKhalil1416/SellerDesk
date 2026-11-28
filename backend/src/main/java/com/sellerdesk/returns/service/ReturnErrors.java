package com.sellerdesk.returns.service;

import com.sellerdesk.common.error.ApiError;
import com.sellerdesk.common.error.AppException;
import com.sellerdesk.common.error.BusinessRuleException;
import com.sellerdesk.common.error.ResourceNotFoundException;
import com.sellerdesk.order.service.OrderErrors;
import com.sellerdesk.returns.model.ReturnStatus;
import java.util.List;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;

/**
 * Error codes of the Returns module (docs/modules/RETURNS.md §6). {@code ORDER_NOT_RETURNABLE} and
 * {@code RETURN_QUANTITY_EXCEEDED} come from {@link OrderErrors}, because the order checks them.
 */
public final class ReturnErrors {

    public static final String NOT_FOUND = "NOT_FOUND";
    public static final String INVALID_RETURN_STATUS = "INVALID_RETURN_STATUS";
    public static final String RETURN_LOSS_REQUIRED = "RETURN_LOSS_REQUIRED";
    public static final String REQUEST_ID_REUSED = "REQUEST_ID_REUSED";

    private ReturnErrors() {
    }

    /** Unknown <b>or of another shop</b>: the two look the same. */
    public static ResourceNotFoundException returnNotFound() {
        return new ResourceNotFoundException(NOT_FOUND, "Return not found");
    }

    /** {@code 404} pointing at {@code items[i].variantId}: the variant is not in this order. */
    public static AppException variantNotInOrder(List<ApiError.FieldError> fieldErrors) {
        return new ReturnError(HttpStatus.NOT_FOUND, NOT_FOUND, "Variant not found in this order", fieldErrors);
    }

    public static BusinessRuleException invalidStatus(ReturnStatus current, String action) {
        return new BusinessRuleException(INVALID_RETURN_STATUS, "Cannot " + action + " a return that is " + current);
    }

    public static BusinessRuleException lossRequired() {
        return new BusinessRuleException(RETURN_LOSS_REQUIRED,
                "Enter the return shipping loss (0 if there was none) before closing the return");
    }

    public static BusinessRuleException requestIdReused() {
        return new BusinessRuleException(REQUEST_ID_REUSED,
                "This requestId was already used for a different return. Send a new requestId");
    }

    /** A SHIPPED order whose parcel is still with the courier: its RETURNED event creates the return. */
    public static BusinessRuleException shipmentActive() {
        return new BusinessRuleException(OrderErrors.SHIPMENT_ACTIVE,
                "The parcel is still with the courier. The return is created when the courier reports it returned.");
    }

    /** Handled globally as {@code 409 CONCURRENT_MODIFICATION}. */
    public static OptimisticLockingFailureException staleVersion() {
        return new OptimisticLockingFailureException("Return was changed by someone else");
    }

    static final class ReturnError extends AppException {
        ReturnError(HttpStatus status, String code, String message, List<ApiError.FieldError> fieldErrors) {
            super(status, code, message, fieldErrors);
        }
    }
}
