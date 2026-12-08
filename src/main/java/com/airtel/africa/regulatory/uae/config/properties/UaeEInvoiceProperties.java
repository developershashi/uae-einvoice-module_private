package com.airtel.africa.regulatory.uae.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Typed, fail-fast configuration for the UAE e-invoicing module (prefix {@code uae.einvoice}).
 * Secrets are never given a default and never printed ({@link CredentialsProperties#toString()} is masked).
 */
@ConfigurationProperties(prefix = "uae.einvoice")
public record UaeEInvoiceProperties(
        @DefaultValue JfcProperties jfc,
        @DefaultValue RetryProperties retry,
        @DefaultValue DuplicateProperties duplicate,
        @DefaultValue AuditProperties audit,
        @DefaultValue StatusSyncProperties statusSync,
        @DefaultValue RequestProperties request,
        @DefaultValue CallbackProperties callback,
        Map<String, SourceProperties> sources) {

    public UaeEInvoiceProperties {
        // source system names are matched case-insensitively
        sources = sources == null ? Map.of() : sources.entrySet().stream()
                .collect(Collectors.toUnmodifiableMap(e -> normalise(e.getKey()), Map.Entry::getValue));
    }

    /** Normalises a source-system name for lookup. */
    public static String normalise(String sourceSystem) {
        return sourceSystem == null ? "" : sourceSystem.trim().toUpperCase(Locale.ROOT);
    }

}
