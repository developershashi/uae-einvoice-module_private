package com.airtel.africa.regulatory.uae.service;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.UaeEInvoiceProperties;
import com.airtel.africa.regulatory.uae.exception.UaeException;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Status callback from JFC: {@code POST /v1/esb/callbacks/jfc}.
 *
 * <p>Steps: check the shared secret, read the document id and the status blocks, update the stored
 * transaction, queue the status for the source system. The answer is quick (one short database transaction);
 * copying the status to ERP or SV happens afterwards in the background workers, never inside the callback.
 *
 * <p>A repeated callback is harmless (unchanged values write nothing). A callback for a document ESB does not
 * know is acknowledged and audited, not rejected, so JFC does not retry it endlessly.
 */
@Slf4j
@Service
@ConditionalOnUaeEInvoice
@ConditionalOnProperty(prefix = "uae.einvoice.callback", name = "enabled", havingValue = "true")
public class JfcCallbackService {

    /** Result of one callback. */
    public enum Result {
        /** The document is known; its status was applied (or was already current). */
        UPDATED,
        /** No transaction has this document id. */
        IGNORED
    }

    private final TxnStore store;
    private final AuditTrail audit;
    private final UaeEInvoiceProperties.Callback config;
    private final byte[] secret;

    public JfcCallbackService(TxnStore store, AuditTrail audit, UaeEInvoiceProperties properties) {
        this.store = store;
        this.audit = audit;
        this.config = properties.callback();
        this.secret = config.secret().getBytes(StandardCharsets.UTF_8);
        log.info("JFC callback endpoint is ON: secret header '{}', document id path '{}'", config.secretHeader(),
                config.documentUuidPath());
    }

    public Result handle(String correlationId, String suppliedSecret, String body) {
        authenticate(suppliedSecret, correlationId);

        JsonNode root = JsonSupport.parseObject(body).orElseThrow(UaeException::malformedJson);
        // JFC may wrap the document as {"document":[{...}]}; accept the bare object as well
        JsonNode document = OutcomeClassifier.firstDocument(body).orElse(root);

        String documentUuid = JsonSupport.textAt(document, config.documentUuidPath());
        if (!StringUtils.hasText(documentUuid)) {
            throw UaeException.missingField(config.documentUuidPath());
        }
        documentUuid = documentUuid.trim();
        String compliance = JsonSupport.textAt(document, config.complianceStatusPath());
        String delivery = JsonSupport.textAt(document, config.deliveryStatusPath());
        String event = JsonSupport.textAt(document, config.eventTypePath());

        int found = store.recordCallbackStatus(documentUuid, compliance, delivery);
        String detail = "uuid=" + documentUuid + " event=" + event + " compliance=" + compliance
                + " delivery=" + delivery;
        if (found == 0) {
            log.warn("JFC callback for unknown document corr={} {}", correlationId, detail);
            audit.record(null, correlationId, "JFC", null, AuditTrail.CALLBACK_UNKNOWN, 200, detail, body);
            return Result.IGNORED;
        }
        log.info("JFC callback applied corr={} {} rows={}", correlationId, detail, found);
        audit.record(null, correlationId, "JFC", null, AuditTrail.CALLBACK_RECEIVED, 200, detail, body);
        return Result.UPDATED;
    }

    /** Constant-time comparison, so the check leaks nothing through timing. The secret is never logged. */
    private void authenticate(String supplied, String correlationId) {
        boolean ok = supplied != null
                && MessageDigest.isEqual(secret, supplied.getBytes(StandardCharsets.UTF_8));
        if (!ok) {
            log.warn("JFC callback refused corr={}: missing or wrong secret in header '{}'", correlationId,
                    config.secretHeader());
            throw UaeException.callbackUnauthorized();
        }
    }
}
