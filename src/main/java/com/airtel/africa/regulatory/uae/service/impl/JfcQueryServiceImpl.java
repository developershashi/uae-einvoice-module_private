package com.airtel.africa.regulatory.uae.service.impl;

import com.airtel.africa.regulatory.uae.client.JfcClient;
import com.airtel.africa.regulatory.uae.client.JfcTechnicalException;
import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.properties.UaeEInvoiceProperties;
import com.airtel.africa.regulatory.uae.constants.AuditEvent;
import com.airtel.africa.regulatory.uae.exception.UaeException;
import com.airtel.africa.regulatory.uae.model.CallerContext;
import com.airtel.africa.regulatory.uae.model.JfcAction;
import com.airtel.africa.regulatory.uae.model.JfcResponse;
import com.airtel.africa.regulatory.uae.model.ProxyResult;
import com.airtel.africa.regulatory.uae.persistence.AuditTrail;
import com.airtel.africa.regulatory.uae.persistence.TxnStore;
import com.airtel.africa.regulatory.uae.service.JfcQueryService;
import com.airtel.africa.regulatory.uae.util.JsonSupport;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Read-only JFC calls: document status and received (purchase) invoices. They are idempotent, so ESB does
 * not retry them: on a technical failure the caller simply repeats the call. Answers are returned unchanged.
 */
@Slf4j
@Service
@ConditionalOnUaeEInvoice
public class JfcQueryServiceImpl implements JfcQueryService {

    static final Set<String> EVENT_TYPES = Set.of("ComplianceSubmitted", "ComplianceDelivered");
    private static final Pattern SCOPE = Pattern.compile("[A-Za-z0-9._-]{1,128}");

    private final JfcClient jfc;
    private final TxnStore store;
    private final AuditTrail audit;
    private final Set<Integer> retryableStatuses;
    private final String actionField;

    public JfcQueryServiceImpl(JfcClient jfc, TxnStore store, AuditTrail audit, UaeEInvoiceProperties properties) {
        this.jfc = jfc;
        this.store = store;
        this.audit = audit;
        this.retryableStatuses = properties.retry().retryableStatuses();
        this.actionField = properties.retry().jfcActionField();
    }

    /** {@code POST /v1/jfc/ComplianceDelivery/document_submissions/event/{eventType}}. */
    @Override
    public ProxyResult queryDocumentStatus(CallerContext ctx, String eventType, String body) {
        if (!EVENT_TYPES.contains(eventType)) {
            throw UaeException.invalidParameter("eventType", "Must be one of " + EVENT_TYPES);
        }
        JsonNode request = JsonSupport.parseObject(body).orElseThrow(UaeException::malformedJson);

        JfcResponse response = call(ctx, () -> jfc.queryDocumentStatus(ctx.legalEntityUnitCode(), eventType, body));
        audit.record(null, ctx.correlationId(), ctx.sourceSystem(), ctx.legalEntityUnitCode(),
                AuditEvent.STATUS_CALL, response.status(), "event=" + eventType, response.body());
        ProxyResult result = toResult(ctx, response);
        rememberStatus(ctx, JsonSupport.text(request, "documentUUID"), response);
        return result;
    }

    /** {@code GET /v1/jfc/ComplianceDelivery/received_documents/scope/{scope}}. */
    @Override
    public ProxyResult fetchReceivedDocuments(CallerContext ctx, String scope) {
        if (scope == null || !SCOPE.matcher(scope).matches()) {
            throw UaeException.invalidParameter("scope", "Must be 1 to 128 characters: letters, digits, '.', '_' or '-'");
        }
        JfcResponse response = call(ctx, () -> jfc.fetchReceivedDocuments(ctx.legalEntityUnitCode(), scope));
        // Bodies carry Base64 invoices and can be large: audit only the size, never the content.
        audit.record(null, ctx.correlationId(), ctx.sourceSystem(), ctx.legalEntityUnitCode(),
                AuditEvent.RECEIVED_CALL, response.status(), "bytes=" + response.body().length(), null);
        return toResult(ctx, response);
    }

    private JfcResponse call(CallerContext ctx, java.util.function.Supplier<JfcResponse> request) {
        try {
            return request.get();
        } catch (JfcTechnicalException e) {
            log.warn("JFC unreachable corr={} legalEntity={}: {}", ctx.correlationId(), ctx.legalEntityUnitCode(),
                    e.getMessage());
            throw UaeException.upstreamUnavailable("JFC is temporarily unavailable. Repeat the call later.");
        }
    }

    private ProxyResult toResult(CallerContext ctx, JfcResponse response) {
        int status = response.status();
        if (response.cameFromIntermediary()) {
            throw UaeException.upstreamUnavailable("The request did not reach JFC (HTTP " + status
                    + " from a proxy or gateway). Repeat the call later.");
        }
        if (status == 401 || status == 403) {
            log.error("ALERT JFC rejected the ESB credentials corr={} legalEntity={}", ctx.correlationId(),
                    ctx.legalEntityUnitCode());
            throw UaeException.upstreamCredentials();
        }
        if (retryableStatuses.contains(status)) {
            throw UaeException.upstreamUnavailable("JFC is temporarily unavailable (HTTP " + status
                    + "). Repeat the call later.");
        }
        if (JfcAction.of(JsonSupport.findFieldValues(response.body(), actionField)) == JfcAction.RESEND) {
            throw UaeException.upstreamUnavailable("JFC reported a temporary (Resend) problem. Repeat the call later.");
        }
        if (status >= 500) {
            throw UaeException.upstreamFault("JFC returned HTTP " + status);
        }
        return new ProxyResult(status, response.body());
    }

    /** Best effort: keeps the last known JFC status next to the stored document. */
    private void rememberStatus(CallerContext ctx, String documentUuid, JfcResponse response) {
        if (!response.isSuccessful() || documentUuid == null || documentUuid.isBlank()) {
            return;
        }
        try {
            Optional<JsonNode> document = JsonSupport.firstDocument(response.body());
            if (document.isPresent()) {
                store.recordStatusFromStatusApi(ctx.legalEntityUnitCode(), documentUuid,
                        JsonSupport.text(document.get().path("compliance"), "status"),
                        JsonSupport.text(document.get().path("eDelivery"), "status"));
            }
        } catch (RuntimeException e) {
            log.warn("Could not remember status corr={} uuid={}: {}", ctx.correlationId(), documentUuid, e.toString());
        }
    }
}
