package com.airtel.africa.regulatory.uae.service.engine;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.properties.UaeEInvoiceProperties;
import com.airtel.africa.regulatory.uae.model.JfcAction;
import com.airtel.africa.regulatory.uae.model.JfcResponse;
import com.airtel.africa.regulatory.uae.model.Outcome;
import com.airtel.africa.regulatory.uae.util.JsonSupport;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Turns a JFC answer into an {@link Outcome}. This is the single place that decides what is retried.
 *
 * <p>Retried (technical): the request did not reach JFC, JFC is temporarily unavailable, or JFC says action
 * {@code R} (resend). Never retried: action {@code FR} (fix the data and resend), a rejection, bad credentials.
 * When JFC gives no action, the configured HTTP statuses and "Resend" error codes decide.
 */
@Component
@ConditionalOnUaeEInvoice
public class OutcomeClassifier {

    private final Set<Integer> retryableStatuses;
    private final List<Pattern> resendCodes;
    private final String actionField;

    public OutcomeClassifier(UaeEInvoiceProperties properties) {
        this.retryableStatuses = properties.retry().retryableStatuses();
        this.resendCodes = properties.retry().jfcResendCodes().stream().map(Pattern::compile).toList();
        this.actionField = properties.retry().jfcActionField();
    }

    public Outcome classify(JfcResponse response) {
        int status = response.status();
        if (response.cameFromIntermediary()) {
            return Outcome.technical(status, "Request did not reach JFC: HTTP " + status
                    + " came from a proxy or gateway, not from JFC");
        }
        if (status == 401 || status == 403) {
            return failure(Outcome.Kind.CREDENTIAL_ERROR, status, "JFC rejected the ESB credentials (HTTP " + status + ")");
        }
        if (retryableStatuses.contains(status)) {
            return Outcome.technical(status, "JFC temporarily unavailable (HTTP " + status + ")");
        }
        JfcAction action = JfcAction.of(JsonSupport.findFieldValues(response.body(), actionField));
        return response.isSuccessful() ? classifySuccess(response, action) : classifyFailure(response, action);
    }

    /** HTTP 2xx: accepted when JFC gave a document id, otherwise the action or the error code decides. */
    private Outcome classifySuccess(JfcResponse response, JfcAction action) {
        int status = response.status();
        Optional<JsonNode> document = JsonSupport.firstDocument(response.body());
        if (document.isEmpty()) {
            return failure(Outcome.Kind.PLATFORM_ERROR, status, "JFC answered HTTP " + status + " with an unreadable body");
        }
        JsonNode doc = document.get();
        String uuid = JsonSupport.text(doc, "documentUUID");
        String compliance = JsonSupport.text(doc.path("compliance"), "status");
        String delivery = JsonSupport.text(doc.path("eDelivery"), "status");
        if (StringUtils.hasText(uuid)) {
            return new Outcome(Outcome.Kind.ACCEPTED, status, uuid, compliance, delivery, "Accepted by JFC");
        }
        if (isTemporary(response, action)) {
            return Outcome.technical(status, "JFC reported a Resend (technical) error");
        }
        return new Outcome(Outcome.Kind.REJECTED, status, null, compliance, delivery,
                "Rejected by JFC (" + action + "): " + JsonSupport.text(doc, "eventType"));
    }

    /** HTTP 4xx/5xx from JFC: the action or the error code decides; an unexplained 5xx is not retried. */
    private Outcome classifyFailure(JfcResponse response, JfcAction action) {
        int status = response.status();
        if (isTemporary(response, action)) {
            return Outcome.technical(status, "JFC reported a Resend (technical) error (HTTP " + status + ")");
        }
        if (action == JfcAction.NONE && status >= 500) {
            return failure(Outcome.Kind.PLATFORM_ERROR, status, "JFC returned HTTP " + status);
        }
        return failure(Outcome.Kind.REJECTED, status, "Rejected by JFC (" + action + ", HTTP " + status + ")");
    }

    private static Outcome failure(Outcome.Kind kind, int status, String detail) {
        return new Outcome(kind, status, null, null, null, detail);
    }

    /** Resend: JFC said action R, or (when it gave no action) the answer carries a configured Resend error code. */
    private boolean isTemporary(JfcResponse response, JfcAction action) {
        return action == JfcAction.RESEND
                || (action == JfcAction.NONE && resendCodes.stream().anyMatch(p -> p.matcher(response.body()).find()));
    }
}
