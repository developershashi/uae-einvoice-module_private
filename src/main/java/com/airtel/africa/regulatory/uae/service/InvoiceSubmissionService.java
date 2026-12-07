package com.airtel.africa.regulatory.uae.service;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.exception.UaeException;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Submit invoice: {@code POST /v1/esb/ComplianceDeliveryV2}.
 *
 * <p>ESB checks only what it needs to track the document (well-formed JSON and {@code DocumentNo}) and the
 * duplicate rule; every other validation belongs to JFC. The body goes to JFC unchanged and the JFC answer
 * comes back unchanged.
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

    public InvoiceSubmissionService(TxnStore store, SubmissionExecutor executor, AuditTrail audit) {
        this.store = store;
        this.executor = executor;
        this.audit = audit;
    }

    public ProxyResult submit(CallerContext ctx, String body) {
        String documentNo = extractDocumentNo(body);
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

    /** Reads Document.BasicInfo.DocumentNo; the only field ESB itself needs. */
    static String extractDocumentNo(String body) {
        JsonNode root = JsonSupport.parseObject(body).orElseThrow(UaeException::malformedJson);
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
