package com.airtel.africa.regulatory.uae.model;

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

    /**
     * Whether a document already stored in this state may be submitted again for the same legal entity unit
     * and DocumentNo.
     *
     * <ul>
     *   <li>Duplicate check on: only a document JFC rejected ({@code REJECTED}) or that failed on our side
     *       ({@code ERROR}) may be corrected and resent. Anything accepted, in progress, waiting for retry or
     *       dead-lettered is a duplicate.</li>
     *   <li>Duplicate check off (JFC alone polices duplicates): resend is allowed unless an attempt is
     *       running.</li>
     * </ul>
     */
    public boolean mayResubmit(boolean duplicateCheckEnabled) {
        if (duplicateCheckEnabled) {
            return this == REJECTED || this == ERROR;
        }
        return !inFlight();
    }
}
