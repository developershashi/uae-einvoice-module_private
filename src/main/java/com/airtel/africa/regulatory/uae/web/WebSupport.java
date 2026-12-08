package com.airtel.africa.regulatory.uae.web;

import com.airtel.africa.regulatory.uae.exception.UaeException;
import jakarta.servlet.http.HttpServletRequest;

import java.nio.charset.StandardCharsets;

/** Small helpers shared by the UAE controllers. */
final class WebSupport {

    private WebSupport() {
    }

    /** Body as UTF-8 text; an empty body is a malformed request. */
    static String utf8(byte[] body) {
        if (body == null || body.length == 0) {
            throw UaeException.malformedJson();
        }
        return new String(body, StandardCharsets.UTF_8);
    }

    /** Correlation id set by {@link CorrelationIdFilter}. */
    static String correlationId(HttpServletRequest request) {
        Object id = request.getAttribute(CorrelationIdFilter.ATTRIBUTE);
        return id == null ? CorrelationIdFilter.resolve(null) : id.toString();
    }
}
