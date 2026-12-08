package com.airtel.africa.regulatory.uae.service;

import com.airtel.africa.regulatory.uae.model.CallerContext;
import com.airtel.africa.regulatory.uae.model.ProxyResult;

/**
 * Submit invoice: {@code POST /v1/jfc/ComplianceDeliveryV2}.
 *
 * <p>ESB checks that the body is a JSON object, that {@code DocumentNo} and every field listed in
 * {@code uae.einvoice.request.mandatory-fields} are present, and the duplicate rule. All other validation
 * belongs to JFC. The body goes to JFC unchanged and the JFC answer comes back unchanged.
 */
public interface InvoiceSubmissionService {

    /**
     * Stores the invoice, sends it to JFC and returns JFC's answer.
     *
     * @throws com.airtel.africa.regulatory.uae.exception.UaeException for a bad request, a duplicate, or when JFC cannot be used
     */
    ProxyResult submitInvoice(CallerContext ctx, String body);
}
