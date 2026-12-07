package com.airtel.africa.regulatory.uae.service;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.UaeEInvoiceProperties;
import com.airtel.africa.regulatory.uae.exception.UaeException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Decides whether a source system may act for a legal entity unit. Authentication of the caller itself
 * (token or key) is done by the API gateway in front of ESB; here the identity is trusted and only the
 * entitlement is checked, from configuration, so onboarding a new source needs no code change.
 */
@Slf4j
@Component
@ConditionalOnUaeEInvoice
public class CallerAuthorizer {

    private final UaeEInvoiceProperties properties;

    public CallerAuthorizer(UaeEInvoiceProperties properties) {
        this.properties = properties;
    }

    public CallerContext authorize(String sourceSystemHeader, String legalEntityHeader, String correlationId) {
        if (!StringUtils.hasText(sourceSystemHeader)) {
            throw UaeException.missingHeader("X-Source-System");
        }
        if (!StringUtils.hasText(legalEntityHeader)) {
            throw UaeException.missingHeader("X-Legal-Entity-Unit-Code");
        }
        String source = UaeEInvoiceProperties.normalise(sourceSystemHeader);
        String legalEntity = legalEntityHeader.trim();

        UaeEInvoiceProperties.Source configured = properties.sources().get(source);
        if (configured == null) {
            log.warn("Rejected call corr={} unknown source system '{}'", correlationId, source);
            throw UaeException.unknownSource(sourceSystemHeader.trim());
        }
        if (!configured.allows(legalEntity)) {
            log.warn("Rejected call corr={} source={} not allowed for legalEntity={}", correlationId, source,
                    legalEntity);
            throw UaeException.legalEntityNotAllowed(source, legalEntity);
        }
        return new CallerContext(source, legalEntity, correlationId);
    }
}
