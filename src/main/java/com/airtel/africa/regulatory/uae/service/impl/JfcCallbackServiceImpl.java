package com.airtel.africa.regulatory.uae.service.impl;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.properties.CallbackProperties;
import com.airtel.africa.regulatory.uae.config.properties.UaeEInvoiceProperties;
import com.airtel.africa.regulatory.uae.constants.AuditEvent;
import com.airtel.africa.regulatory.uae.exception.UaeException;
import com.airtel.africa.regulatory.uae.model.CallbackResult;
import com.airtel.africa.regulatory.uae.persistence.AuditTrail;
import com.airtel.africa.regulatory.uae.persistence.TxnStore;
import com.airtel.africa.regulatory.uae.service.JfcCallbackService;
import com.airtel.africa.regulatory.uae.util.JsonSupport;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Status callback from JFC: {@code POST /v1/jfc/callback}.
 *
 * <p>Steps: check the shared secret (only when one is configured), read the document id and the status
 * blocks, update the stored transaction, queue the status for the source system. The answer is quick (one
 * short database transaction);
 * copying the status to ERP or SV happens afterwards in the background workers, never inside the callback.
 *
 * <p>A repeated callback is harmless (unchanged values write nothing). A callback for a document ESB does not
 * know is acknowledged and audited, not rejected, so JFC does not retry it endlessly.
 */
@Slf4j
@Service
@ConditionalOnUaeEInvoice
@ConditionalOnProperty(prefix = "uae.einvoice.callback", name = "enabled", havingValue = "true")
public class JfcCallbackServiceImpl implements JfcCallbackService {

    private final TxnStore store;
    private final AuditTrail audit;
    private final CallbackProperties config;
    private final byte[] secret;

    public JfcCallbackServiceImpl(TxnStore store, AuditTrail audit, UaeEInvoiceProperties properties) {
        this.store = store;
        this.audit = audit;
        this.config = properties.callback();
        this.secret = config.secretRequired() ? config.secret().getBytes(StandardCharsets.UTF_8) : null;
        if (secret == null) {
            log.warn("JFC callback endpoint is ON without a shared secret: the API gateway in front of ESB must "
                    + "authenticate JFC, and ESB must not be reachable except through it");
        } else {
            log.info("JFC callback endpoint is ON: secret header '{}'", config.secretHeader());
        }
        log.info("JFC callback document id path '{}'", config.documentUuidPath());
    }

    @Override
    public CallbackResult applyCallback(String correlationId, String suppliedSecret, String body) {
        authenticate(suppliedSecret, correlationId);

        JsonNode root = JsonSupport.parseObject(body).orElseThrow(UaeException::malformedJson);
        // JFC may wrap the document as {"document":[{...}]}; accept the bare object as well
        JsonNode document = JsonSupport.firstDocument(body).orElse(root);

        String documentUuid = JsonSupport.textAt(document, config.documentUuidPath());
        if (!StringUtils.hasText(documentUuid)) {
            throw UaeException.missingField(config.documentUuidPath());
        }
        documentUuid = documentUuid.trim();
        String compliance = JsonSupport.textAt(document, config.complianceStatusPath());
        String delivery = JsonSupport.textAt(document, config.deliveryStatusPath());
        String event = JsonSupport.textAt(document, config.eventTypePath());

        int found = store.applyCallbackStatus(documentUuid, compliance, delivery);
        String detail = "uuid=" + documentUuid + " event=" + event + " compliance=" + compliance
                + " delivery=" + delivery;
        if (found == 0) {
            log.warn("JFC callback for unknown document corr={} {}", correlationId, detail);
            audit.record(null, correlationId, "JFC", null, AuditEvent.CALLBACK_UNKNOWN, 200, detail, body);
            return CallbackResult.IGNORED;
        }
        log.info("JFC callback applied corr={} {} rows={}", correlationId, detail, found);
        audit.record(null, correlationId, "JFC", null, AuditEvent.CALLBACK_RECEIVED, 200, detail, body);
        return CallbackResult.UPDATED;
    }

    /** Constant-time comparison, so the check leaks nothing through timing. The secret is never logged. */
    private void authenticate(String supplied, String correlationId) {
        if (secret == null) {
            return; // the gateway already authenticated the caller
        }
        boolean ok = supplied != null
                && MessageDigest.isEqual(secret, supplied.getBytes(StandardCharsets.UTF_8));
        if (!ok) {
            log.warn("JFC callback refused corr={}: missing or wrong secret in header '{}'", correlationId,
                    config.secretHeader());
            throw UaeException.callbackUnauthorized();
        }
    }
}
