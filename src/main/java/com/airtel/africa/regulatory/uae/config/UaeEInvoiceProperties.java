package com.airtel.africa.regulatory.uae.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Typed, fail-fast configuration for the UAE e-invoicing module (prefix {@code uae.einvoice}).
 * Secrets are never given a default and never printed ({@link Credentials#toString()} is masked).
 */
@ConfigurationProperties(prefix = "uae.einvoice")
public record UaeEInvoiceProperties(
        @DefaultValue Jfc jfc,
        @DefaultValue Retry retry,
        @DefaultValue Duplicate duplicate,
        @DefaultValue Audit audit,
        Map<String, Source> sources) {

    public UaeEInvoiceProperties {
        // source system names are matched case-insensitively
        sources = sources == null ? Map.of() : sources.entrySet().stream()
                .collect(Collectors.toUnmodifiableMap(e -> normalise(e.getKey()), Map.Entry::getValue));
    }

    /** Normalises a source-system name for lookup. */
    public static String normalise(String sourceSystem) {
        return sourceSystem == null ? "" : sourceSystem.trim().toUpperCase(Locale.ROOT);
    }

    /** JFC Fatoora connection settings. */
    public record Jfc(
            String baseUrl,
            @DefaultValue("/api/v1.2/eInvoice") String apiPath,
            @DefaultValue("5s") Duration connectTimeout,
            @DefaultValue("30s") Duration readTimeout,
            String proxyHost,
            Integer proxyPort,
            @DefaultValue Credentials credentials,
            Map<String, Credentials> entityCredentials,
            @DefaultValue SubmitOptions submitOptions) {

        public Jfc {
            Assert.hasText(baseUrl, "uae.einvoice.jfc.base-url must be set");
            URI uri = URI.create(baseUrl.trim());
            Assert.isTrue(uri.getScheme() != null && uri.getHost() != null
                            && (uri.getScheme().equals("https") || uri.getScheme().equals("http")),
                    "uae.einvoice.jfc.base-url must be an http(s) URL");
            baseUrl = baseUrl.trim().replaceAll("/+$", "");
            Assert.isTrue(apiPath.startsWith("/"), "uae.einvoice.jfc.api-path must start with '/'");
            apiPath = apiPath.replaceAll("/+$", "");
            Assert.isTrue(positive(connectTimeout) && positive(readTimeout),
                    "uae.einvoice.jfc timeouts must be positive");
            Assert.isTrue(proxyHost == null || proxyHost.isBlank() || proxyPort != null,
                    "uae.einvoice.jfc.proxy-port is required with proxy-host");
            Assert.isTrue(credentials.isComplete(),
                    "uae.einvoice.jfc.credentials (api-key, secret-user, secret-password) must be set");
            entityCredentials = entityCredentials == null ? Map.of() : Map.copyOf(entityCredentials);
            entityCredentials.forEach((entity, c) -> Assert.isTrue(c.isComplete(),
                    "uae.einvoice.jfc.entity-credentials." + entity + " is incomplete"));
        }

        /** True when an outbound proxy is configured. */
        public boolean hasProxy() {
            return StringUtils.hasText(proxyHost);
        }
    }

    /** JFC credentials ({@code x-api-key}, {@code secret-user}, {@code secret-password}). */
    public record Credentials(String apiKey, String secretUser, String secretPassword) {

        public boolean isComplete() {
            return StringUtils.hasText(apiKey) && StringUtils.hasText(secretUser)
                    && StringUtils.hasText(secretPassword);
        }

        @Override
        public String toString() {
            return "Credentials[apiKey=****, secretUser=****, secretPassword=****]";
        }
    }

    /** Constant JFC submit query options (contract section 4.3). */
    public record SubmitOptions(
            @DefaultValue("1") int saveXml,
            @DefaultValue("1") int submit,
            @DefaultValue("1") int getXmlQrCodeOnly,
            @DefaultValue("0") int getQrCodeOnly,
            @DefaultValue("0") int base64) {
    }

    /** Retry and dead-letter policy for technical failures towards JFC. */
    public record Retry(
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
            @DefaultValue({"W-50001", "Y-60001", "K-3000[1-8]", "I-500-400"}) List<String> jfcResendCodes) {

        public Retry {
            Assert.isTrue(maxAttempts >= 1, "uae.einvoice.retry.max-attempts must be >= 1");
            Assert.isTrue(multiplier >= 1.0, "uae.einvoice.retry.multiplier must be >= 1");
            Assert.isTrue(jitter >= 0.0 && jitter <= 1.0, "uae.einvoice.retry.jitter must be within 0..1");
            Assert.isTrue(maxPerRun >= 1, "uae.einvoice.retry.max-per-run must be >= 1");
            Assert.isTrue(positive(window) && positive(initialDelay) && positive(maxDelay)
                    && positive(pollInterval) && positive(lease), "uae.einvoice.retry durations must be positive");
            retryableStatuses = Set.copyOf(retryableStatuses);
            jfcResendCodes = List.copyOf(jfcResendCodes);
        }
    }

    /** ESB-side duplicate protection on (legalEntityUnitCode, DocumentNo). */
    public record Duplicate(@DefaultValue("true") boolean checkEnabled) {
    }

    /** Audit trail settings. */
    public record Audit(@DefaultValue("true") boolean storeBodies) {
    }

    /** A configured source system and the legal entity units it may use ({@code *} = any). */
    public record Source(@DefaultValue Set<String> legalEntities) {

        public Source {
            legalEntities = Set.copyOf(legalEntities);
        }

        public boolean allows(String legalEntityUnitCode) {
            return legalEntities.contains("*") || legalEntities.contains(legalEntityUnitCode);
        }
    }

    private static boolean positive(Duration d) {
        return d != null && !d.isZero() && !d.isNegative();
    }
}
