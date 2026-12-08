package com.airtel.africa.regulatory.uae.util;

import com.airtel.africa.regulatory.uae.exception.UaeException;
import com.airtel.africa.regulatory.uae.filter.CorrelationIdFilter;
import jakarta.servlet.http.HttpServletRequest;

import java.nio.charset.StandardCharsets;

/** Small helpers shared by the UAE controllers. */
public final class WebSupport {

    private WebSupport() {
    }

    /** Body as UTF-8 text; an empty body is a malformed request. */
    public static String utf8(byte[] body) {
        if (body == null || body.length == 0) {
            throw UaeException.malformedJson();
        }
        return new String(body, StandardCharsets.UTF_8);
    }

    /** Correlation id set by {@link CorrelationIdFilter}. */
    public static String correlationId(HttpServletRequest request) {
        Object id = request.getAttribute(CorrelationIdFilter.ATTRIBUTE);
        return id == null ? CorrelationIdFilter.resolve(null) : id.toString();
    }
}
