package com.airtel.africa.regulatory.uae.service;

import com.airtel.africa.regulatory.uae.model.CallerContext;
import com.airtel.africa.regulatory.uae.model.ProxyResult;

/**
 * Read-only JFC calls: document status and received (purchase) invoices. They are idempotent, so ESB does
 * not retry them: on a technical failure the caller simply repeats the call. Answers are returned unchanged.
 */
public interface JfcQueryService {

    /** {@code POST /v1/esb/ComplianceDelivery/document_submissions/event/{eventType}}. */
    ProxyResult status(CallerContext ctx, String eventType, String body);

    /** {@code GET /v1/esb/ComplianceDelivery/received_documents/scope/{scope}}. */
    ProxyResult receivedDocuments(CallerContext ctx, String scope);
}
