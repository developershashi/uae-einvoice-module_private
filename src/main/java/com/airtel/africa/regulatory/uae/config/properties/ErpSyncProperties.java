package com.airtel.africa.regulatory.uae.config.properties;

import com.airtel.africa.regulatory.uae.model.TxnState;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.Assert;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Copies JFC results into the source system's own database table (the source system provides the
 * database and table). Off by default; when on, every setting marked required must be present or the
 * service refuses to start. Table and column names come from configuration only and are checked
 * against a strict identifier pattern, so they can never carry SQL.
 */
public record ErpSyncProperties(
        @DefaultValue("false") boolean enabled,
        /** Source systems whose results are written back (matches X-Source-System). */
        @DefaultValue("ERP") Set<String> sourceSystems,
        @DefaultValue ErpDbProperties db,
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

    public ErpSyncProperties {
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
            Assert.isTrue(Checks.positive(initialDelay) && Checks.positive(maxDelay) && Checks.positive(pollInterval)
                    && Checks.positive(lease), "uae.einvoice.erp-sync durations must be positive");
        }
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }

    public boolean appliesTo(String sourceSystem) {
        return enabled && sourceSystems.contains(UaeEInvoiceProperties.normalise(sourceSystem));
    }
}
