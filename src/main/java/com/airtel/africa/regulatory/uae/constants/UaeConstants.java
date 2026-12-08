package com.airtel.africa.regulatory.uae.constants;

/** Names fixed by the ESB contract: headers and API paths. */
public final class UaeConstants {

    public static final String HEADER_SOURCE_SYSTEM = "X-Source-System";
    public static final String HEADER_LEGAL_ENTITY = "X-Legal-Entity-Unit-Code";
    public static final String HEADER_CORRELATION_ID = "X-Correlation-Id";

    public static final String API_PREFIX = "/v1/esb";
    public static final String PATH_SUBMIT = API_PREFIX + "/ComplianceDeliveryV2";
    public static final String PATH_STATUS = API_PREFIX + "/ComplianceDelivery/document_submissions/event/{eventType}";
    public static final String PATH_RECEIVED = API_PREFIX + "/ComplianceDelivery/received_documents/scope/{scope}";
    /** Default path of the JFC callback; can be changed with {@code uae.einvoice.callback.path}. */
    public static final String PATH_CALLBACK_DEFAULT = API_PREFIX + "/callbacks/jfc";

    private UaeConstants() {
    }
}
