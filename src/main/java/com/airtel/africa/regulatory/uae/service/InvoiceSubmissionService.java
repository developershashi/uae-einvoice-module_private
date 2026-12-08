package com.airtel.africa.regulatory.uae.service;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.UaeEInvoiceProperties;
import com.airtel.africa.regulatory.uae.exception.UaeException;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * Submit invoice: {@code POST /v1/esb/ComplianceDeliveryV2}.
 *
 * <p>ESB checks that the body is a JSON object, that {@code DocumentNo} is present, that every field listed in
 * {@code uae.einvoice.request.mandatory-fields} is present, and the duplicate rule. All other validation
 * belongs to JFC. The body goes to JFC unchanged and the JFC answer comes back unchanged.
 */
@Slf4j
@Service
@ConditionalOnUaeEInvoice
public class InvoiceSubmissionService {

    static final String DOCUMENT_NO_PATH = "Document.BasicInfo.DocumentNo";
    private static final int DOCUMENT_NO_MAX = 255;

    private final TxnStore store;
    private final SubmissionExecutor executor;
    private final AuditTrail audit;
    private final List<String> mandatoryFields;

    public InvoiceSubmissionService(TxnStore store, SubmissionExecutor executor, AuditTrail audit,
                                    UaeEInvoiceProperties properties) {
        this.store = store;
        this.executor = executor;
        this.audit = audit;
        this.mandatoryFields = properties.request().mandatoryFields();
    }

    public ProxyResult submit(CallerContext ctx, String body) {
        JsonNode root = JsonSupport.parseObject(body).orElseThrow(UaeException::malformedJson);
        String documentNo = extractDocumentNo(root);
        requireMandatoryFields(root);
        log.info("Submit received corr={} source={} legalEntity={} doc={}", ctx.correlationId(),
                ctx.sourceSystem(), ctx.legalEntityUnitCode(), documentNo);

        TxnStore.Registration reg;
        try {
            reg = store.register(ctx, documentNo, body);
        } catch (UaeException e) {
            audit.record(null, ctx.correlationId(), ctx.sourceSystem(), ctx.legalEntityUnitCode(),
                    AuditTrail.SOURCE_REQUEST, e.status().value(), "rejected " + e.code() + " doc=" + documentNo, null);
            throw e;
        }
        audit.record(reg.txnId(), ctx.correlationId(), ctx.sourceSystem(), ctx.legalEntityUnitCode(),
                AuditTrail.SOURCE_REQUEST, null, "doc=" + documentNo, body);

        SubmissionExecutor.Result result = executor.execute(new SubmissionExecutor.Attempt(reg.txnId(),
                ctx.sourceSystem(), ctx.legalEntityUnitCode(), ctx.correlationId(), documentNo, body,
                reg.attemptNo(), reg.firstAttemptAt()));
        return toResponse(result);
    }

    private ProxyResult toResponse(SubmissionExecutor.Result result) {
        Outcome outcome = result.outcome();
        return switch (outcome.kind()) {
            case ACCEPTED, REJECTED -> new ProxyResult(result.response().status(), result.response().body());
            case TECHNICAL -> throw UaeException.upstreamUnavailable(result.retryScheduled()
                    ? "JFC is temporarily unavailable. ESB will retry this document automatically; do not resubmit it."
                    : "JFC is unavailable and ESB could not keep retrying. The document needs manual action by the ESB team.");
            case PLATFORM_ERROR -> throw UaeException.upstreamFault(outcome.detail());
            case CREDENTIAL_ERROR -> throw UaeException.upstreamCredentials();
        };
    }

    /**
     * Rejects the request with ESB-400-001 naming the first configured mandatory field that is missing or
     * blank. Nothing is stored or sent to JFC in that case.
     */
    private void requireMandatoryFields(JsonNode root) {
        for (String path : mandatoryFields) {
            if (!JsonSupport.hasValue(root, path)) {
                throw UaeException.missingField(path);
            }
        }
    }

    /** Reads Document.BasicInfo.DocumentNo, the key of the document. */
    static String extractDocumentNo(JsonNode root) {
        String documentNo = JsonSupport.text(root.path("Document").path("BasicInfo"), "DocumentNo");
        if (!StringUtils.hasText(documentNo)) {
            throw UaeException.missingField(DOCUMENT_NO_PATH);
        }
        documentNo = documentNo.trim();
        if (documentNo.length() > DOCUMENT_NO_MAX) {
            throw UaeException.invalidField(DOCUMENT_NO_PATH, "Must not exceed " + DOCUMENT_NO_MAX + " characters");
        }
        return documentNo;
    }
}
