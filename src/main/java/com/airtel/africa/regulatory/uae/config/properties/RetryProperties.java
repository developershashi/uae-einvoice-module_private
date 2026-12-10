package com.airtel.africa.regulatory.uae.config.properties;

import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.Assert;

import java.time.Duration;
import java.util.List;
import java.util.Set;

/** Retry and dead-letter policy for technical failures towards JFC. */
public record RetryProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("50") int maxAttempts,
        @DefaultValue("24h") Duration window,
        @DefaultValue("30s") Duration initialDelay,
        @DefaultValue("2.0") double multiplier,
        @DefaultValue("30m") Duration maxDelay,
        @DefaultValue("0.2") double jitter,
        @DefaultValue("20") int maxPerRun,
        @DefaultValue("15s") Duration pollInterval,
        @DefaultValue("10m") Duration lease,
        @DefaultValue({"408", "425", "429", "502", "503", "504"}) Set<Integer> retryableStatuses,
        @DefaultValue({"W-50001", "Y-60001", "K-3000[1-8]", "I-500-400"}) List<String> jfcResendCodes,
        /** Name of the field in a JFC answer that carries the action: R (resend) or FR (fix and resend). */
        @DefaultValue("action") String jfcActionField) {

    public RetryProperties {
        Assert.isTrue(maxAttempts >= 1, "uae.einvoice.retry.max-attempts must be >= 1");
        Assert.isTrue(multiplier >= 1.0, "uae.einvoice.retry.multiplier must be >= 1");
        Assert.isTrue(jitter >= 0.0 && jitter <= 1.0, "uae.einvoice.retry.jitter must be within 0..1");
        Assert.isTrue(maxPerRun >= 1, "uae.einvoice.retry.max-per-run must be >= 1");
        Assert.isTrue(Checks.positive(window) && Checks.positive(initialDelay) && Checks.positive(maxDelay)
                && Checks.positive(pollInterval) && Checks.positive(lease), "uae.einvoice.retry durations must be positive");
        Assert.hasText(jfcActionField, "uae.einvoice.retry.jfc-action-field must be set");
        retryableStatuses = Set.copyOf(retryableStatuses);
        jfcResendCodes = List.copyOf(jfcResendCodes);
    }
}
