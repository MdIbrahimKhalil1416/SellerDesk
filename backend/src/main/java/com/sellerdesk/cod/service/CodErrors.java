package com.sellerdesk.cod.service;

import com.sellerdesk.cod.model.SettlementStatus;
import com.sellerdesk.common.error.ApiError;
import com.sellerdesk.common.error.AppException;
import com.sellerdesk.common.error.BusinessRuleException;
import com.sellerdesk.common.error.ResourceNotFoundException;
import com.sellerdesk.courier.service.CourierErrors;
import java.util.List;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;

/** Error codes of the COD module (docs/modules/COD.md §5). The frontend switches on them. */
public final class CodErrors {

    public static final String NOT_FOUND = "NOT_FOUND";
    public static final String SHIPMENT_NOT_SETTLEABLE = CourierErrors.SHIPMENT_NOT_SETTLEABLE;
    public static final String SHIPMENT_ALREADY_SETTLED = "SHIPMENT_ALREADY_SETTLED";
    public static final String SETTLEMENT_CLOSED = "SETTLEMENT_CLOSED";
    public static final String SETTLEMENT_NOT_POSITIVE = "SETTLEMENT_NOT_POSITIVE";
    public static final String INVALID_SETTLEMENT_STATUS = "INVALID_SETTLEMENT_STATUS";
    public static final String REQUEST_ID_REUSED = "REQUEST_ID_REUSED";

    private CodErrors() {
    }

    /** Unknown <b>or of another shop</b>: the two look the same. */
    public static ResourceNotFoundException settlementNotFound() {
        return new ResourceNotFoundException(NOT_FOUND, "Settlement not found");
    }

    public static ResourceNotFoundException shipmentNotFound() {
        return new ResourceNotFoundException(NOT_FOUND, "Shipment not found");
    }

    /** {@code 404} pointing at the {@code shipmentIds[i]} that are unknown or of another shop. */
    public static AppException shipmentsNotFound(List<ApiError.FieldError> fieldErrors) {
        return new CodError(HttpStatus.NOT_FOUND, NOT_FOUND, "Some shipments were not found", fieldErrors);
    }

    /** {@code 409}, one field error per shipment that is not OPEN (other provider, in a settlement, fees missing...). */
    public static AppException notSettleable(List<ApiError.FieldError> fieldErrors) {
        return new CodError(HttpStatus.CONFLICT, SHIPMENT_NOT_SETTLEABLE,
                fieldErrors.size() == 1 ? fieldErrors.get(0).message()
                        : fieldErrors.size() + " shipments cannot be put into this settlement", fieldErrors);
    }

    /** A parallel settlement claimed some of the shipments first. */
    public static BusinessRuleException alreadySettled() {
        return new BusinessRuleException(SHIPMENT_ALREADY_SETTLED,
                "Some shipments were just put into another settlement. Reload the list and try again");
    }

    public static BusinessRuleException closed(SettlementStatus status) {
        return new BusinessRuleException(SETTLEMENT_CLOSED, "No more payments can be recorded: the settlement is " + status);
    }

    public static BusinessRuleException notPositive(long expected) {
        return new BusinessRuleException(SETTLEMENT_NOT_POSITIVE, "These shipments add up to " + expected
                + " poisha: the courier would owe nothing. Add delivered shipments to the settlement");
    }

    public static BusinessRuleException invalidStatus(SettlementStatus current, String action) {
        return new BusinessRuleException(INVALID_SETTLEMENT_STATUS, "Cannot " + action + " a settlement that is " + current);
    }

    public static BusinessRuleException requestIdReused() {
        return new BusinessRuleException(REQUEST_ID_REUSED,
                "This requestId was already used for something different. Send a new requestId");
    }

    /** Handled globally as {@code 409 CONCURRENT_MODIFICATION}. */
    public static OptimisticLockingFailureException staleVersion() {
        return new OptimisticLockingFailureException("Settlement was changed by someone else");
    }

    static final class CodError extends AppException {
        CodError(HttpStatus status, String code, String message, List<ApiError.FieldError> fieldErrors) {
            super(status, code, message, fieldErrors);
        }
    }
}
