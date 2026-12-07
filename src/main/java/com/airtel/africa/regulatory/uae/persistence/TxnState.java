package com.airtel.africa.regulatory.uae.persistence;

/**
 * Lifecycle of a submitted invoice inside ESB.
 *
 * <pre>
 * SUBMITTING -> ACCEPTED                      JFC accepted it (documentUUID stored)
 *            -> REJECTED                      JFC rejected it: fix the data and resend
 *            -> RETRY_PENDING -> RETRYING ... technical failure, ESB retries (lease based)
 *                             -> DEAD         retries exhausted: dead-letter, needs manual action
 *            -> ERROR                         ESB or JFC platform problem that is not retried
 * </pre>
 */
public enum TxnState {
    SUBMITTING,
    ACCEPTED,
    REJECTED,
    RETRY_PENDING,
    RETRYING,
    ERROR,
    DEAD;

    /** True while an attempt is (or may still be) running, so a second submission must not start. */
    public boolean inFlight() {
        return this == SUBMITTING || this == RETRYING;
    }
}
