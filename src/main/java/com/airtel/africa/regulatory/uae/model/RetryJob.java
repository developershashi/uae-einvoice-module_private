package com.airtel.africa.regulatory.uae.model;

import java.time.Instant;

/** An attempt claimed for retry, copied out so no entity leaves its transaction. */
public record RetryJob(String txnId, String sourceSystem, String legalEntityUnitCode, String correlationId,
                       String documentNo, String payload, int attemptNo, Instant firstAttemptAt) {
}
