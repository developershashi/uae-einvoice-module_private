package com.airtel.africa.regulatory.uae.exception;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.controller.JfcCallbackController;
import com.airtel.africa.regulatory.uae.dto.CallbackResponse;
import com.airtel.africa.regulatory.uae.filter.CorrelationIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Renders errors of the JFC callback endpoint in the same body as its success answer
 * ({@link CallbackResponse}), so JFC reads one structure whatever happens. The source-system APIs keep the
 * contract's {@code errors[]} format in {@link UaeExceptionHandler}.
 */
@Slf4j
@RestControllerAdvice(assignableTypes = JfcCallbackController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
@ConditionalOnUaeEInvoice
public class JfcCallbackExceptionHandler {

    @ExceptionHandler(UaeException.class)
    public ResponseEntity<CallbackResponse> handleEsbError(UaeException e, HttpServletRequest request) {
        String correlationId = correlationId(request);
        if (e.status().is5xxServerError()) {
            log.error("Callback answered {} {} corr={}: {}", e.status().value(), e.code(), correlationId,
                    e.getMessage());
        } else {
            log.warn("Callback answered {} {} corr={} field={}: {}", e.status().value(), e.code(), correlationId,
                    e.field(), e.getMessage());
        }
        return build(e, correlationId);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<CallbackResponse> handleUnexpected(Exception e, HttpServletRequest request) {
        String correlationId = correlationId(request);
        log.error("Unexpected failure in callback corr={}", correlationId, e);
        return build(UaeException.internal(), correlationId);
    }

    private static ResponseEntity<CallbackResponse> build(UaeException e, String correlationId) {
        return ResponseEntity.status(e.status()).contentType(MediaType.APPLICATION_JSON)
                .body(CallbackResponse.error(correlationId, e.code(), e.getMessage(), e.field()));
    }

    private static String correlationId(HttpServletRequest request) {
        Object id = request.getAttribute(CorrelationIdFilter.ATTRIBUTE);
        return id == null ? "unknown" : id.toString();
    }
}
