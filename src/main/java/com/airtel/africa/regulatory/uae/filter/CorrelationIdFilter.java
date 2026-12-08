package com.airtel.africa.regulatory.uae.filter;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.constants.UaeConstants;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

/**
 * Gives every UAE e-invoicing request a correlation id: the caller's {@code X-Correlation-Id} when it is a
 * valid UUID, otherwise a new one. The id is put in the logging context, exposed to the controller and
 * returned in the response header, including on error responses.
 */
@Slf4j
@Component
@ConditionalOnUaeEInvoice
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String HEADER = UaeConstants.HEADER_CORRELATION_ID;
    public static final String ATTRIBUTE = CorrelationIdFilter.class.getName() + ".id";
    static final String MDC_KEY = "correlationId";
    static final String PATH_PREFIX = UaeConstants.API_PREFIX + "/";

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(PATH_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String id = resolve(request.getHeader(HEADER));
        request.setAttribute(ATTRIBUTE, id);
        response.setHeader(HEADER, id);
        MDC.put(MDC_KEY, id);
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }

    public static String resolve(String supplied) {
        if (supplied != null && !supplied.isBlank()) {
            try {
                return UUID.fromString(supplied.trim()).toString();
            } catch (IllegalArgumentException e) {
                log.warn("Ignoring X-Correlation-Id that is not a UUID");
            }
        }
        return UUID.randomUUID().toString();
    }
}
