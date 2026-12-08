package com.airtel.africa.regulatory.uae.service.impl;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.properties.SourceProperties;
import com.airtel.africa.regulatory.uae.config.properties.UaeEInvoiceProperties;
import com.airtel.africa.regulatory.uae.constants.UaeConstants;
import com.airtel.africa.regulatory.uae.exception.UaeException;
import com.airtel.africa.regulatory.uae.model.CallerContext;
import com.airtel.africa.regulatory.uae.service.CallerAuthorizer;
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
public class CallerAuthorizerImpl implements CallerAuthorizer {

    private final UaeEInvoiceProperties properties;

    public CallerAuthorizerImpl(UaeEInvoiceProperties properties) {
        this.properties = properties;
    }

    @Override
    public CallerContext authorize(String sourceSystemHeader, String legalEntityHeader, String correlationId) {
        if (!StringUtils.hasText(sourceSystemHeader)) {
            throw UaeException.missingHeader(UaeConstants.HEADER_SOURCE_SYSTEM);
        }
        if (!StringUtils.hasText(legalEntityHeader)) {
            throw UaeException.missingHeader(UaeConstants.HEADER_LEGAL_ENTITY);
        }
        String source = UaeEInvoiceProperties.normalise(sourceSystemHeader);
        String legalEntity = legalEntityHeader.trim();

        SourceProperties configured = properties.sources().get(source);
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
