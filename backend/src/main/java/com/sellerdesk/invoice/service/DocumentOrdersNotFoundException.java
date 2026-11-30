package com.sellerdesk.invoice.service;

import com.sellerdesk.common.error.ApiError;
import com.sellerdesk.common.error.AppException;
import java.util.List;
import org.springframework.http.HttpStatus;

/**
 * {@code 404 NOT_FOUND}: an order to print is unknown or belongs to another shop (the two are
 * never told apart). In a bulk request, {@code fieldErrors} names each missing id by position.
 */
public class DocumentOrdersNotFoundException extends AppException {

    public DocumentOrdersNotFoundException(List<ApiError.FieldError> missing) {
        super(HttpStatus.NOT_FOUND, "NOT_FOUND", missing.size() > 1 ? "Some orders were not found" : "Order not found",
                missing);
    }
}
