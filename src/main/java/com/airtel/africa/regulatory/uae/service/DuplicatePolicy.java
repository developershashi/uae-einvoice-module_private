package com.airtel.africa.regulatory.uae.service;

import com.airtel.africa.regulatory.uae.persistence.TxnState;

/**
 * Decides whether a document that already exists for (legal entity unit, DocumentNo) may be submitted again.
 *
 * <ul>
 *   <li>Check enabled: only a document JFC rejected ({@code REJECTED}) or that failed for a reason on our
 *       side ({@code ERROR}) may be corrected and resent. Anything accepted, in progress, waiting for retry or
 *       dead-lettered is a duplicate.</li>
 *   <li>Check disabled (JFC alone polices duplicates): resend is allowed unless an attempt is running.</li>
 * </ul>
 */
final class DuplicatePolicy {

    private DuplicatePolicy() {
    }

    static boolean mayResubmit(TxnState existing, boolean checkEnabled) {
        if (checkEnabled) {
            return existing == TxnState.REJECTED || existing == TxnState.ERROR;
        }
        return !existing.inFlight();
    }
}
