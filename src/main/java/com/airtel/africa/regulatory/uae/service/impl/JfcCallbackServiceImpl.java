package com.airtel.africa.regulatory.uae.service.impl;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.properties.CallbackProperties;
import com.airtel.africa.regulatory.uae.config.properties.UaeEInvoiceProperties;
import com.airtel.africa.regulatory.uae.constants.AuditEvent;
import com.airtel.africa.regulatory.uae.exception.UaeException;
import com.airtel.africa.regulatory.uae.model.CallbackResult;
import com.airtel.africa.regulatory.uae.model.JfcAction;
import com.airtel.africa.regulatory.uae.model.StatusSyncJob;
import com.airtel.africa.regulatory.uae.service.engine.RetryPolicy;
import com.airtel.africa.regulatory.uae.sync.NotificationFailure;
import com.airtel.africa.regulatory.uae.sync.SourceSystemNotifier;
import com.airtel.africa.regulatory.uae.sync.SourceSystemNotifiers;
import com.airtel.africa.regulatory.uae.persistence.AuditTrail;
import com.airtel.africa.regulatory.uae.persistence.TxnStore;
import com.airtel.africa.regulatory.uae.service.JfcCallbackService;
import com.airtel.africa.regulatory.uae.util.JsonSupport;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.Optional;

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
    private final RetryPolicy retryPolicy;
    private final SourceSystemNotifiers notifiers;
    private final String actionField;
    private final Clock clock;
    private final byte[] secret;

    public JfcCallbackServiceImpl(TxnStore store, AuditTrail audit, UaeEInvoiceProperties properties,
                                  RetryPolicy retryPolicy, SourceSystemNotifiers notifiers,
                                  @Qualifier("uaeEInvoiceClock") Clock clock) {
        this.store = store;
        this.audit = audit;
        this.config = properties.callback();
        this.retryPolicy = retryPolicy;
        this.notifiers = notifiers;
        this.clock = clock;
        this.actionField = properties.retry().jfcActionField();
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
        JfcAction action = JfcAction.of(JsonSupport.findFieldValues(document, actionField));

        String detail = "uuid=" + documentUuid + " event=" + event + " compliance=" + compliance
                + " delivery=" + delivery + " action=" + action;
        int found = store.applyCallback(documentUuid, compliance, delivery, document, action,
                config.retryOnResend(), retryPolicy);
        if (found == 0) {
            return handleUnknownDocument(correlationId, documentUuid, compliance, delivery, document, detail, body);
        }
        log.info("JFC callback applied corr={} {} rows={}", correlationId, detail, found);
        audit.record(null, correlationId, "JFC", null, AuditEvent.CALLBACK_RECEIVED, 200, detail, body);
        return CallbackResult.UPDATED;
    }

    /**
     * ESB has no record of the document. The source system is told anyway (HLD: a callback always updates the
     * source system), its row found by the JFC document id. If it has no such row the callback is acknowledged and
     * audited as unknown.
     */
    private CallbackResult handleUnknownDocument(String correlationId, String documentUuid, String compliance,
                                                 String delivery, JsonNode document, String detail, String body) {
        String source = UaeEInvoiceProperties.normalise(config.unknownDocumentSource());
        StatusSyncJob job = new StatusSyncJob(null, source, null, null, correlationId, null, compliance, delivery,
                documentUuid, null, JsonSupport.mergeDocument(null, document), 1, clock.instant());
        String problem = updateSourceSystem(job);
        if (problem == null) {
            log.info("JFC callback without ESB record: {} updated corr={} {}", source, correlationId, detail);
            audit.record(null, correlationId, "JFC", null, AuditEvent.CALLBACK_RECEIVED, 200,
                    detail + " (no ESB record, " + source + " updated by document id)", body);
            return CallbackResult.UPDATED;
        }
        log.warn("JFC callback for unknown document corr={} {}: {}", correlationId, detail, problem);
        audit.record(null, correlationId, "JFC", null, AuditEvent.CALLBACK_UNKNOWN, 200,
                detail + " (" + problem + ")", body);
        return CallbackResult.IGNORED;
    }

    /**
     * @return null when the source system was updated, otherwise why it was not
     * @throws UaeException 503 when the source system is unreachable, so that JFC delivers the callback again
     */
    private String updateSourceSystem(StatusSyncJob job) {
        Optional<SourceSystemNotifier> notifier = notifiers.findFor(job.sourceSystem());
        if (notifier.isEmpty()) {
            return "status sync is not enabled for " + job.sourceSystem();
        }
        try {
            notifier.get().notifyByDocumentUuid(job);
            return null;
        } catch (NotificationFailure e) {
            if (e.permanent()) {
                return e.getMessage();
            }
            log.error("JFC callback could not update {} corr={}: {}", job.sourceSystem(), job.correlationId(),
                    e.getMessage());
            throw UaeException.upstreamUnavailable("The source system could not be updated now. "
                    + "Send the callback again later.");
        }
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
