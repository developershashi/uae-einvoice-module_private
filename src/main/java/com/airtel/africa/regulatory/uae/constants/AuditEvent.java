package com.airtel.africa.regulatory.uae.constants;

/** Names of the events written to the audit trail ({@code uae_einvoice_audit.event}). */
public final class AuditEvent {

    public static final String SOURCE_REQUEST = "SOURCE_REQUEST";
    public static final String JFC_EXCHANGE = "JFC_EXCHANGE";
    public static final String JFC_UNREACHABLE = "JFC_UNREACHABLE";
    public static final String RETRY_SCHEDULED = "RETRY_SCHEDULED";
    public static final String DEAD_LETTERED = "DEAD_LETTERED";
    public static final String STATUS_CALL = "STATUS_CALL";
    public static final String RECEIVED_CALL = "RECEIVED_CALL";
    public static final String CALLBACK_RECEIVED = "CALLBACK_RECEIVED";
    public static final String CALLBACK_UNKNOWN = "CALLBACK_UNKNOWN";

    private AuditEvent() {
    }
}
