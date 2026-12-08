package com.airtel.africa.regulatory.uae.model;

import java.time.Instant;

/** A registered attempt. */
public record Registration(String txnId, int attemptNo, Instant firstAttemptAt) {
}
