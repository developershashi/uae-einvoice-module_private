package com.airtel.africa.regulatory.uae.model;

/**
 * Meaning of one attempt to submit a document to JFC.
 *
 * @param kind             what happened
 * @param httpStatus       JFC HTTP status, or 0 when JFC was not reached
 * @param documentUuid     JFC document id when JFC accepted the document
 * @param complianceStatus JFC compliance block status, when present
 * @param deliveryStatus   JFC delivery block status, when present
 * @param detail           short human readable reason (never contains secrets or document content)
 */
public record Outcome(Kind kind, int httpStatus, String documentUuid, String complianceStatus,
                      String deliveryStatus, String detail) {

    /** Classification of an attempt. */
    public enum Kind {
        /** JFC accepted the document; it has a documentUUID. */
        ACCEPTED,
        /** JFC rejected the document (validation or business rule): fix the data and resend. */
        REJECTED,
        /** JFC unreachable or temporarily failing: safe to retry unchanged. */
        TECHNICAL,
        /** JFC failed in a way ESB does not retry (unexpected status or unreadable answer). */
        PLATFORM_ERROR,
        /** JFC rejected the credentials held by ESB. */
        CREDENTIAL_ERROR
    }

    public static Outcome technical(int httpStatus, String detail) {
        return new Outcome(Kind.TECHNICAL, httpStatus, null, null, null, detail);
    }
}
