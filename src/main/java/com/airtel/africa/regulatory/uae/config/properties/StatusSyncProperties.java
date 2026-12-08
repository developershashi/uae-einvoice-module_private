package com.airtel.africa.regulatory.uae.config.properties;

import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.Assert;

import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Delivery of a document's status to the source system that sent it (prefix
 * {@code uae.einvoice.status-sync}). One worker serves every source system; what differs per source (ERP writes
 * to a database table, SV calls an API) is in {@link SyncSourceProperties}. A source is served only when its
 * {@code enabled} is true. The settings here (attempts, back-off, polling) are shared by all sources.
 */
public record StatusSyncProperties(
        @DefaultValue("500") int errorMaxLength,
        @DefaultValue("20") int maxAttempts,
        @DefaultValue("30s") Duration initialDelay,
        @DefaultValue("2.0") double multiplier,
        @DefaultValue("15m") Duration maxDelay,
        @DefaultValue("10s") Duration pollInterval,
        @DefaultValue("50") int maxPerRun,
        @DefaultValue("5m") Duration lease,
        Map<String, SyncSourceProperties> sources) {

    public StatusSyncProperties {
        // source system names are matched case-insensitively
        sources = sources == null ? Map.of() : sources.entrySet().stream()
                .collect(Collectors.toUnmodifiableMap(e -> UaeEInvoiceProperties.normalise(e.getKey()),
                        Map.Entry::getValue));
        if (anyEnabled(sources)) {
            Assert.isTrue(maxAttempts >= 1 && maxPerRun >= 1 && errorMaxLength >= 1 && multiplier >= 1.0,
                    "uae.einvoice.status-sync numeric settings are out of range");
            Assert.isTrue(Checks.positive(initialDelay) && Checks.positive(maxDelay) && Checks.positive(pollInterval)
                    && Checks.positive(lease), "uae.einvoice.status-sync durations must be positive");
        }
    }

    private static boolean anyEnabled(Map<String, SyncSourceProperties> sources) {
        return sources.values().stream().anyMatch(SyncSourceProperties::enabled);
    }

    public boolean anyEnabled() {
        return anyEnabled(sources);
    }

    /** True when status of a document from this source system must be delivered. */
    public boolean appliesTo(String sourceSystem) {
        SyncSourceProperties source = sources.get(UaeEInvoiceProperties.normalise(sourceSystem));
        return source != null && source.enabled();
    }
}
