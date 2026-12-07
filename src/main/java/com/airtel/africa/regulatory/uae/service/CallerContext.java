package com.airtel.africa.regulatory.uae.service;

/**
 * Who is calling and for which legal entity, after authorization.
 *
 * @param sourceSystem        configured source system name, upper case (for example {@code ERP})
 * @param legalEntityUnitCode JFC {@code legalentityunitcode} to use
 * @param correlationId       trace id of the call
 */
public record CallerContext(String sourceSystem, String legalEntityUnitCode, String correlationId) {
}
