package com.airtel.africa.regulatory.uae.service;

import com.airtel.africa.regulatory.uae.model.CallerContext;

/**
 * Decides whether a source system may act for a legal entity unit. Authentication of the caller itself
 * (token or key) is done by the API gateway in front of ESB; here the identity is trusted and only the
 * entitlement is checked, from configuration, so onboarding a new source needs no code change.
 */
public interface CallerAuthorizer {

    /**
     * @throws com.airtel.africa.regulatory.uae.exception.UaeException 400 for a missing header, 401 for an unknown source system, 403
     *                                    when the source may not use the legal entity unit
     */
    CallerContext authorize(String sourceSystemHeader, String legalEntityHeader, String correlationId);
}
