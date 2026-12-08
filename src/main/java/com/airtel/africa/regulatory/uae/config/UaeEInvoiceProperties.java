package com.airtel.africa.regulatory.uae.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

import com.airtel.africa.regulatory.uae.persistence.TxnState;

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
        @DefaultValue ErpSync erpSync,
        @DefaultValue Request request,
        @DefaultValue Callback callback,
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
            @DefaultValue SubmitOptions submitOptions,
            /**
             * true (default): use the platform's own proxied RestClient from kernel ("proxiedRestClient"),
             * so proxy, TLS and logging come from the OpCo's standard setup. false: use a dedicated client
             * built here from connect-timeout, read-timeout and proxy-host/port.
             */
            @DefaultValue("true") boolean useKernelClient) {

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

    /**
     * Checks ESB makes on an incoming invoice before it is stored and sent to JFC. The body itself is never
     * mapped or changed: ESB only looks whether each listed field is present and not blank.
     *
     * @param mandatoryFields dotted JSON paths that must be present, for example
     *                        {@code Document.Seller.EndpointID}. Empty list = no field check.
     *                        {@code Document.BasicInfo.DocumentNo} is always required (it is the document key).
     */
    public record Request(
            @DefaultValue({"Document.BasicInfo.DocumentNo", "Document.Seller.EndpointID",
                    "Document.Buyer.EndpointID"}) List<String> mandatoryFields) {

        private static final java.util.regex.Pattern PATH =
                java.util.regex.Pattern.compile("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*");

        public Request {
            mandatoryFields = mandatoryFields == null ? List.of() : mandatoryFields.stream()
                    .map(String::trim).filter(s -> !s.isEmpty()).distinct().toList();
            mandatoryFields.forEach(path -> Assert.isTrue(PATH.matcher(path).matches(),
                    "uae.einvoice.request.mandatory-fields: '" + path
                            + "' must be a dotted path such as Document.Seller.EndpointID"));
        }
    }

    /**
     * Status callback from JFC to ESB ({@code POST /v1/esb/callbacks/jfc}). Off by default: switch it on only
     * after JFC has confirmed that it sends callbacks and how it authenticates them. When on, the secret
     * must be set (at least 16 characters) or the service refuses to start.
     *
     * @param secretHeader        header in which JFC sends the shared secret
     * @param secret              the shared secret; no default, never printed
     * @param documentUuidPath    dotted path of the JFC document id inside the callback document
     * @param complianceStatusPath dotted path of the compliance status
     * @param deliveryStatusPath  dotted path of the delivery status
     * @param eventTypePath       dotted path of the event type (logged only)
     */
    public record Callback(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("X-Callback-Secret") String secretHeader,
            String secret,
            @DefaultValue("documentUUID") String documentUuidPath,
            @DefaultValue("compliance.status") String complianceStatusPath,
            @DefaultValue("eDelivery.status") String deliveryStatusPath,
            @DefaultValue("eventType") String eventTypePath) {

        private static final java.util.regex.Pattern PATH =
                java.util.regex.Pattern.compile("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*");

        public Callback {
            if (enabled) {
                Assert.hasText(secretHeader, "uae.einvoice.callback.secret-header must be set");
                Assert.isTrue(secret != null && secret.length() >= 16,
                        "uae.einvoice.callback.secret must be set and at least 16 characters");
                for (String path : new String[]{documentUuidPath, complianceStatusPath, deliveryStatusPath,
                        eventTypePath}) {
                    Assert.isTrue(path != null && PATH.matcher(path).matches(),
                            "uae.einvoice.callback paths must be dotted JSON paths such as compliance.status");
                }
            }
        }

        @Override
        public String toString() {
            return "Callback[enabled=" + enabled + ", secretHeader=" + secretHeader + ", secret=****]";
        }
    }

    /** ESB-side duplicate protection on (legalEntityUnitCode, DocumentNo). */
    public record Duplicate(@DefaultValue("true") boolean checkEnabled) {
    }

    /** Audit trail settings. */
    public record Audit(@DefaultValue("true") boolean storeBodies) {
    }

    /**
     * Copies JFC results into the source system's own database table (the source system provides the
     * database and table). Off by default; when on, every setting marked required must be present or the
     * service refuses to start. Table and column names come from configuration only and are checked
     * against a strict identifier pattern, so they can never carry SQL.
     */
    public record ErpSync(
            @DefaultValue("false") boolean enabled,
            /** Source systems whose results are written back (matches X-Source-System). */
            @DefaultValue("ERP") Set<String> sourceSystems,
            @DefaultValue ErpDb db,
            /** Required. Table to update, optionally schema-qualified. */
            String table,
            /** Required. Column holding the DocumentNo that identifies the row. */
            String documentNoColumn,
            /** Optional. Column holding the legal entity unit code, added to the row match when set. */
            String legalEntityColumn,
            /** Optional target columns; leave unset to skip that value. */
            String stateColumn,
            String complianceStatusColumn,
            String deliveryStatusColumn,
            String documentUuidColumn,
            String errorColumn,
            /** Optional column set to the database's CURRENT_TIMESTAMP on every update. */
            String updatedAtColumn,
            /** Value written to the state column per ESB state; unmapped states are written by name. */
            Map<TxnState, String> stateValues,
            @DefaultValue("500") int errorMaxLength,
            @DefaultValue("20") int maxAttempts,
            @DefaultValue("30s") Duration initialDelay,
            @DefaultValue("2.0") double multiplier,
            @DefaultValue("15m") Duration maxDelay,
            @DefaultValue("10s") Duration pollInterval,
            @DefaultValue("50") int maxPerRun,
            @DefaultValue("5m") Duration lease) {

        private static final java.util.regex.Pattern TABLE =
                java.util.regex.Pattern.compile("[A-Za-z_][A-Za-z0-9_$#]*(\\.[A-Za-z_][A-Za-z0-9_$#]*)?");
        private static final java.util.regex.Pattern COLUMN =
                java.util.regex.Pattern.compile("[A-Za-z_][A-Za-z0-9_$#]*");

        public ErpSync {
            sourceSystems = sourceSystems.stream().map(UaeEInvoiceProperties::normalise)
                    .collect(Collectors.toUnmodifiableSet());
            stateValues = stateValues == null ? Map.of() : Map.copyOf(stateValues);
            if (enabled) {
                Assert.isTrue(db.isComplete(), "uae.einvoice.erp-sync.db (url, username, password) must be set");
                Assert.isTrue(table != null && TABLE.matcher(table).matches(),
                        "uae.einvoice.erp-sync.table must be a plain [schema.]table name");
                Assert.isTrue(!sourceSystems.isEmpty(), "uae.einvoice.erp-sync.source-systems must not be empty");
                for (String column : new String[]{documentNoColumn, legalEntityColumn, stateColumn,
                        complianceStatusColumn, deliveryStatusColumn, documentUuidColumn, errorColumn,
                        updatedAtColumn}) {
                    Assert.isTrue(column == null || column.isBlank() || COLUMN.matcher(column).matches(),
                            "uae.einvoice.erp-sync column names must be plain identifiers");
                }
                Assert.hasText(documentNoColumn, "uae.einvoice.erp-sync.document-no-column must be set");
                Assert.isTrue(hasText(stateColumn) || hasText(complianceStatusColumn)
                                || hasText(deliveryStatusColumn) || hasText(documentUuidColumn)
                                || hasText(errorColumn),
                        "uae.einvoice.erp-sync needs at least one column to update");
                Assert.isTrue(maxAttempts >= 1 && maxPerRun >= 1 && errorMaxLength >= 1 && multiplier >= 1.0,
                        "uae.einvoice.erp-sync numeric settings are out of range");
                Assert.isTrue(positive(initialDelay) && positive(maxDelay) && positive(pollInterval)
                        && positive(lease), "uae.einvoice.erp-sync durations must be positive");
            }
        }

        private static boolean hasText(String s) {
            return s != null && !s.isBlank();
        }

        public boolean appliesTo(String sourceSystem) {
            return enabled && sourceSystems.contains(normalise(sourceSystem));
        }
    }

    /** Connection to the source system's database. The password has no default and is never printed. */
    public record ErpDb(
            String url,
            String username,
            String password,
            /** Optional; the driver is normally found from the URL. */
            String driverClassName,
            @DefaultValue("3") int maxPoolSize,
            @DefaultValue("5s") Duration connectTimeout,
            @DefaultValue("10s") Duration queryTimeout) {

        public boolean isComplete() {
            return StringUtils.hasText(url) && StringUtils.hasText(username) && StringUtils.hasText(password);
        }

        @Override
        public String toString() {
            return "ErpDb[url=" + url + ", username=****, password=****]";
        }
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
