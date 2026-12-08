package com.airtel.africa.regulatory.uae.model;

import java.time.Instant;

/** A row whose status must be copied to the source system's database. */
public record ErpJob(String txnId, String legalEntityUnitCode, String documentNo, String correlationId,
                     TxnState state, String complianceStatus, String deliveryStatus, String documentUuid,
                     String error, int attemptNo, Instant updatedAt) {
}
