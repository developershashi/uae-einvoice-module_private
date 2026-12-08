package com.airtel.africa.regulatory.uae.exception;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.controller.JfcCallbackController;
import com.airtel.africa.regulatory.uae.controller.UaeEInvoiceController;
import com.airtel.africa.regulatory.uae.dto.EsbErrorResponse;
import com.airtel.africa.regulatory.uae.filter.CorrelationIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;

/**
 * Renders errors of the UAE controllers in the contract's format. Scoped to {@code UaeEInvoiceController} and
 * {@code JfcCallbackController} only, so it never changes how any other regulator's API reports errors.
 */
@Slf4j
@RestControllerAdvice(assignableTypes = {UaeEInvoiceController.class, JfcCallbackController.class})
@Order(Ordered.HIGHEST_PRECEDENCE) // must win over kernel's global handler for this controller
@ConditionalOnUaeEInvoice
public class UaeExceptionHandler {

    @ExceptionHandler(UaeException.class)
    public ResponseEntity<EsbErrorResponse> handleEsbError(UaeException e, HttpServletRequest request) {
        String correlationId = correlationId(request);
        if (e.status().is5xxServerError()) {
            log.error("Returning {} {} corr={}: {}", e.status().value(), e.code(), correlationId, e.getMessage());
        } else {
            log.warn("Returning {} {} corr={} field={}: {}", e.status().value(), e.code(), correlationId, e.field(),
                    e.getMessage());
        }
        return build(e, correlationId);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<EsbErrorResponse> handleUnexpected(Exception e, HttpServletRequest request) {
        String correlationId = correlationId(request);
        log.error("Unexpected failure corr={}", correlationId, e);
        return build(UaeException.internal(), correlationId);
    }

    private static ResponseEntity<EsbErrorResponse> build(UaeException e, String correlationId) {
        EsbErrorResponse body = new EsbErrorResponse(correlationId,
                List.of(new EsbErrorResponse.Error(e.code(), e.field(), e.getMessage())));
        return ResponseEntity.status(e.status()).contentType(MediaType.APPLICATION_JSON).body(body);
    }

    private static String correlationId(HttpServletRequest request) {
        Object id = request.getAttribute(CorrelationIdFilter.ATTRIBUTE);
        return id == null ? "unknown" : id.toString();
    }
}
