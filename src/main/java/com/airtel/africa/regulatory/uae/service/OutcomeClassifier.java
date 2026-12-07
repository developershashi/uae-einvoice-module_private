package com.airtel.africa.regulatory.uae.service;

import com.airtel.africa.regulatory.uae.client.JfcResponse;
import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.UaeEInvoiceProperties;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Turns a JFC answer into an {@link Outcome}. This is the single place that decides what is retried:
 * only technical conditions (configured HTTP statuses, or a JFC "Resend" error code) are retried; a
 * validation rejection is never retried and the caller must fix the data.
 */
@Component
@ConditionalOnUaeEInvoice
public class OutcomeClassifier {

    private final Set<Integer> retryableStatuses;
    private final List<Pattern> resendCodes;

    public OutcomeClassifier(UaeEInvoiceProperties properties) {
        this.retryableStatuses = properties.retry().retryableStatuses();
        this.resendCodes = properties.retry().jfcResendCodes().stream().map(Pattern::compile).toList();
    }

    public Outcome classify(JfcResponse response) {
        int status = response.status();
        if (status == 401 || status == 403) {
            return new Outcome(Outcome.Kind.CREDENTIAL_ERROR, status, null, null, null,
                    "JFC rejected the ESB credentials (HTTP " + status + ")");
        }
        if (retryableStatuses.contains(status)) {
            return Outcome.technical(status, "JFC temporarily unavailable (HTTP " + status + ")");
        }

        Optional<JsonNode> document = firstDocument(response.body());
        if (response.isSuccessful()) {
            if (document.isEmpty()) {
                return new Outcome(Outcome.Kind.PLATFORM_ERROR, status, null, null, null,
                        "JFC answered HTTP " + status + " with an unreadable body");
            }
            JsonNode doc = document.get();
            String uuid = JsonSupport.text(doc, "documentUUID");
            String compliance = JsonSupport.text(doc.path("compliance"), "status");
            String delivery = JsonSupport.text(doc.path("eDelivery"), "status");
            if (StringUtils.hasText(uuid)) {
                return new Outcome(Outcome.Kind.ACCEPTED, status, uuid, compliance, delivery, "Accepted by JFC");
            }
            if (isResendError(response.body())) {
                return Outcome.technical(status, "JFC reported a Resend (technical) error");
            }
            return new Outcome(Outcome.Kind.REJECTED, status, null, compliance, delivery,
                    "Rejected by JFC: " + JsonSupport.text(doc, "eventType"));
        }

        if (isResendError(response.body())) {
            return Outcome.technical(status, "JFC reported a Resend (technical) error (HTTP " + status + ")");
        }
        if (status >= 500) {
            return new Outcome(Outcome.Kind.PLATFORM_ERROR, status, null, null, null,
                    "JFC returned HTTP " + status);
        }
        return new Outcome(Outcome.Kind.REJECTED, status, null, null, null, "Rejected by JFC (HTTP " + status + ")");
    }

    private boolean isResendError(String body) {
        return body != null && resendCodes.stream().anyMatch(p -> p.matcher(body).find());
    }

    /** First element of {@code document[]}, or the object itself when it already is a document. */
    static Optional<JsonNode> firstDocument(String body) {
        Optional<JsonNode> root = JsonSupport.parseObject(body);
        if (root.isEmpty()) {
            return Optional.empty();
        }
        JsonNode documents = root.get().get("document");
        if (documents != null && documents.isArray()) {
            return documents.isEmpty() ? Optional.empty() : Optional.of(documents.get(0));
        }
        return root.get().has("documentUUID") ? root : Optional.empty();
    }
}
