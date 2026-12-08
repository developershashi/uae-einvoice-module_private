package com.airtel.africa.regulatory.uae.model;

import java.time.Instant;

/** One attempt to execute. */
public record Attempt(String txnId, String sourceSystem, String legalEntityUnitCode, String correlationId,
                      String documentNo, String payload, int attemptNo, Instant firstAttemptAt) {
}
