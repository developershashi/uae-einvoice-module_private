package com.airtel.africa.regulatory.uae.client;

import com.airtel.africa.regulatory.uae.model.JfcResponse;

/**
 * Port to the JFC Fatoora {@code ComplianceDelivery} API. The caller supplies the legal entity unit; the
 * implementation adds credentials, JFC headers and query options. Bodies are passed through unchanged.
 */
public interface JfcClient {

    /** {@code POST /ComplianceDeliveryV2}. */
    JfcResponse submitInvoice(String legalEntityUnitCode, String jsonBody);

    /** {@code POST /ComplianceDelivery/document_submissions/event/{eventType}}. */
    JfcResponse queryDocumentStatus(String legalEntityUnitCode, String eventType, String jsonBody);

    /** {@code GET /ComplianceDelivery/received_documents/scope/{scope}}. */
    JfcResponse fetchReceivedDocuments(String legalEntityUnitCode, String scope);
}
