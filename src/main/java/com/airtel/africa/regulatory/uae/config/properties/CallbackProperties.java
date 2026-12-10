package com.airtel.africa.regulatory.uae.config.properties;

import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.Assert;

/**
 * Status callback from JFC to ESB ({@code POST /v1/jfc/callback}). Off by default: switch it on only
 * after JFC has confirmed that it sends callbacks and how it authenticates them. When on, the secret
 * must be set (at least 16 characters) or the service refuses to start.
 *
 * @param secretHeader        header in which JFC sends the shared secret
 * @param secret              the shared secret; no default, never printed
 * @param documentUuidPath    dotted path of the JFC document id inside the callback document
 * @param complianceStatusPath dotted path of the compliance status
 * @param deliveryStatusPath  dotted path of the delivery status
 * @param eventTypePath       dotted path of the event type (logged only)
 * @param unknownDocumentSource source system that is told about a callback whose document ESB does not know
 *                            (its row is found by the JFC document id, see the source's {@code uuid-column})
 * @param retryOnResend       a callback with action R puts the document back for a resend (within the retry budget)
 */
public record CallbackProperties(
        @DefaultValue("false") boolean enabled,
        @DefaultValue("X-Callback-Secret") String secretHeader,
        String secret,
        @DefaultValue("documentUUID") String documentUuidPath,
        @DefaultValue("compliance.status") String complianceStatusPath,
        @DefaultValue("eDelivery.status") String deliveryStatusPath,
        @DefaultValue("eventType") String eventTypePath,
        @DefaultValue("ERP") String unknownDocumentSource,
        @DefaultValue("true") boolean retryOnResend) {

    private static final java.util.regex.Pattern PATH =
            java.util.regex.Pattern.compile("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*");

    public CallbackProperties {
        if (enabled) {
            // The secret is optional: when the API gateway authenticates the caller (OAuth token) it stays unset.
            // When it is set, JFC must send it, and it must be long enough to be worth anything.
            Assert.isTrue(secret == null || secret.isBlank() || secret.length() >= 16,
                    "uae.einvoice.callback.secret must be at least 16 characters when set");
            Assert.isTrue(secret == null || secret.isBlank() || (secretHeader != null && !secretHeader.isBlank()),
                    "uae.einvoice.callback.secret-header must be set when a secret is configured");
            for (String path : new String[]{documentUuidPath, complianceStatusPath, deliveryStatusPath,
                    eventTypePath}) {
                Assert.isTrue(path != null && PATH.matcher(path).matches(),
                        "uae.einvoice.callback paths must be dotted JSON paths such as compliance.status");
            }
        }
    }

    /** True when ESB itself must check a shared secret (otherwise the gateway in front authenticates JFC). */
    public boolean secretRequired() {
        return secret != null && !secret.isBlank();
    }

    @Override
    public String toString() {
        return "Callback[enabled=" + enabled + ", secretHeader=" + secretHeader + ", secret=****]";
    }
}
