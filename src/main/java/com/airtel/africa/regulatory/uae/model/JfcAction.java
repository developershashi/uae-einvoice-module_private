package com.airtel.africa.regulatory.uae.model;

import java.util.Locale;
import java.util.Set;

/**
 * What JFC says the integration should do about a failed document (HLD "Error Handling" table).
 * {@code FR} (Fix and resend): the data is wrong, correct it first; resending the same document fails the same
 * way, so ESB never retries it. {@code R} (Resend): a temporary problem, send the same document again unchanged.
 */
public enum JfcAction {
    /** No action given by JFC. */
    NONE,
    /** R: temporary problem, ESB resends the same document. */
    RESEND,
    /** FR: wrong data, ESB only stores the failure. */
    FIX_AND_RESEND;

    /**
     * Picks the action from every value JFC gave. FR wins over R: a document with wrong data must not be retried
     * just because another error in the same answer was temporary.
     */
    public static JfcAction of(Set<String> values) {
        boolean fix = false;
        boolean resend = false;
        for (String value : values) {
            String v = value.replaceAll("[\\s_-]", "").toUpperCase(Locale.ROOT);
            if (v.equals("FR") || v.equals("FIXANDRESEND")) {
                fix = true;
            } else if (v.equals("R") || v.equals("RESEND")) {
                resend = true;
            }
        }
        return fix ? FIX_AND_RESEND : resend ? RESEND : NONE;
    }
}
