package com.airtel.africa.regulatory.uae.persistence;

/**
 * Progress of copying a transaction's status into the source system's own database.
 * {@code null} on a row means "nothing to sync" (feature off, other source system, or not yet final).
 */
public enum ErpSyncState {
    /** Waiting to be written, or waiting for the next retry. */
    PENDING,
    /** Written to the source system's table. */
    DONE,
    /** Gave up after the configured attempts; needs manual action. */
    FAILED
}
