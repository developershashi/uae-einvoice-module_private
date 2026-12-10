package com.airtel.africa.regulatory.uae.config.properties;

import com.airtel.africa.regulatory.uae.model.StatusSyncJob;
import com.airtel.africa.regulatory.uae.model.TxnState;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * How the status of a document is delivered to ONE source system (prefix
 * {@code uae.einvoice.status-sync.sources.<SOURCE>}). Two kinds: {@code DB} updates a row in the source
 * system's database, {@code HTTP} calls the source system's API. Everything that differs between source
 * systems (table, columns, URL, body) comes from configuration only. Table and column names are checked
 * against a strict identifier pattern, so configuration can never carry SQL.
 *
 * <p>DB: {@code columns} maps a target column to where its value comes from: {@code @name} is an ESB value
 * (see {@link StatusSyncJob#VALUE_NAMES}), anything else is a dotted path inside the JFC response document, for
 * example {@code compliance.errors}. HTTP: {@code body-template} may contain {@code {{name}}} placeholders;
 * values are JSON-escaped, {@code {{jfcResponse}}} is inserted as is.
 */
public record SyncSourceProperties(
        @DefaultValue("false") boolean enabled,
        /** Required when enabled: DB or HTTP. */
        Type type,

        // ---- DB ----
        @DefaultValue DbConnectionProperties db,
        /** Table to update, optionally schema-qualified. */
        String table,
        /** Column that identifies the row (holds the DocumentNo). */
        String documentNoColumn,
        /** Optional column holding the legal entity unit code, added to the row match when set. */
        String legalEntityColumn,
        /** Optional column holding the JFC document id: used to find the row when a callback arrives for a document ESB has no record of. */
        String uuidColumn,
        /** Optional column set to the database's CURRENT_TIMESTAMP on every update. */
        String updatedAtColumn,
        /** Target column to value source. */
        Map<String, String> columns,
        /** Value written for {@code @state} per ESB state; unmapped states are written by name. */
        Map<TxnState, String> stateValues,

        // ---- HTTP ----
        String url,
        @DefaultValue("POST") String method,
        /** Optional header that carries the credential, for example Authorization. */
        String authHeader,
        String authValue,
        String bodyTemplate,
        @DefaultValue("application/json") String contentType,
        @DefaultValue("200,201,202,204") Set<Integer> successStatuses,
        /** Answers that will not get better by trying again: the status is given up at once. */
        @DefaultValue("400,404,409,422") Set<Integer> permanentFailureStatuses,
        @DefaultValue("5s") Duration connectTimeout,
        @DefaultValue("10s") Duration readTimeout) {

    public enum Type { DB, HTTP }

    private static final Pattern TABLE =
            Pattern.compile("[A-Za-z_][A-Za-z0-9_$#]*(\\.[A-Za-z_][A-Za-z0-9_$#]*)?");
    private static final Pattern COLUMN = Pattern.compile("[A-Za-z_][A-Za-z0-9_$#]*");
    private static final Pattern JSON_PATH = Pattern.compile("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)*");
    private static final Pattern HEADER = Pattern.compile("[A-Za-z0-9-]+");
    public static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([A-Za-z]+)}}");

    public SyncSourceProperties {
        columns = columns == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(columns));
        stateValues = stateValues == null ? Map.of() : Map.copyOf(stateValues);
        successStatuses = successStatuses == null ? Set.of() : Set.copyOf(successStatuses);
        permanentFailureStatuses = permanentFailureStatuses == null ? Set.of() : Set.copyOf(permanentFailureStatuses);
        if (enabled) {
            // A source system that is not configured completely must not stop the whole service: JFC submission
            // and retry do not depend on it. The source is switched off and the reason is logged as an ERROR.
            try {
                Assert.notNull(type, "uae.einvoice.status-sync.sources.<source>.type must be DB or HTTP");
                if (type == Type.DB) {
                    validateDb(db, table, documentNoColumn, legalEntityColumn, uuidColumn, updatedAtColumn, columns);
                } else {
                    validateHttp(url, method, authHeader, authValue, bodyTemplate, successStatuses, connectTimeout,
                            readTimeout);
                }
            } catch (IllegalArgumentException e) {
                LOG.error("Status sync source is enabled but its configuration is incomplete, so it is switched OFF "
                        + "and its source system will NOT be notified until this is fixed: {}", e.getMessage());
                enabled = false;
            }
        }
    }

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(SyncSourceProperties.class);

    private static void validateDb(DbConnectionProperties db, String table, String documentNoColumn,
                                   String legalEntityColumn, String uuidColumn, String updatedAtColumn,
                                   Map<String, String> columns) {
        Assert.isTrue(db != null && db.isComplete(), "status-sync DB source: db.url, db.username and db.password "
                + "must be set");
        Assert.isTrue(table != null && TABLE.matcher(table).matches(),
                "status-sync DB source: table must be a plain [schema.]table name");
        Assert.isTrue(documentNoColumn != null && COLUMN.matcher(documentNoColumn).matches(),
                "status-sync DB source: document-no-column must be set to a plain column name");
        for (String column : new String[]{legalEntityColumn, uuidColumn, updatedAtColumn}) {
            Assert.isTrue(!StringUtils.hasText(column) || COLUMN.matcher(column).matches(),
                    "status-sync DB source: column names must be plain identifiers");
        }
        Assert.isTrue(!columns.isEmpty(), "status-sync DB source: columns needs at least one column to update");
        columns.forEach((column, source) -> {
            Assert.isTrue(COLUMN.matcher(column).matches(),
                    "status-sync DB source: column '" + column + "' is not a plain identifier");
            boolean ok = source != null && (source.startsWith("@")
                    ? StatusSyncJob.VALUE_NAMES.contains(source.substring(1)) : JSON_PATH.matcher(source).matches());
            Assert.isTrue(ok, "status-sync DB source: column '" + column + "' has an invalid value source '"
                    + source + "' (use @" + StatusSyncJob.VALUE_NAMES + " or a dotted JSON path)");
        });
    }

    private static void validateHttp(String url, String method, String authHeader, String authValue,
                                     String bodyTemplate, Set<Integer> successStatuses, Duration connectTimeout,
                                     Duration readTimeout) {
        Assert.isTrue(url != null && (url.startsWith("http://") || url.startsWith("https://")),
                "status-sync HTTP source: url must start with http:// or https://");
        Assert.isTrue("POST".equalsIgnoreCase(method) || "PUT".equalsIgnoreCase(method),
                "status-sync HTTP source: method must be POST or PUT");
        Assert.hasText(bodyTemplate, "status-sync HTTP source: body-template must be set");
        Matcher m = PLACEHOLDER.matcher(bodyTemplate);
        while (m.find()) {
            Assert.isTrue(StatusSyncJob.VALUE_NAMES.contains(m.group(1)),
                    "status-sync HTTP source: unknown placeholder {{" + m.group(1) + "}}; allowed: "
                            + StatusSyncJob.VALUE_NAMES);
        }
        Assert.isTrue(StringUtils.hasText(authHeader) == StringUtils.hasText(authValue),
                "status-sync HTTP source: auth-header and auth-value must be set together");
        Assert.isTrue(!StringUtils.hasText(authHeader) || HEADER.matcher(authHeader).matches(),
                "status-sync HTTP source: auth-header is not a valid header name");
        Assert.isTrue(!successStatuses.isEmpty(), "status-sync HTTP source: success-statuses must not be empty");
        Assert.isTrue(Checks.positive(connectTimeout) && Checks.positive(readTimeout),
                "status-sync HTTP source: timeouts must be positive");
    }

    @Override
    public String toString() {
        return "SyncSource[enabled=" + enabled + ", type=" + type + ", url=" + url + ", authValue=****, db=" + db + "]";
    }
}
