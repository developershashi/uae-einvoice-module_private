package com.airtel.africa.regulatory.uae.sync;

import com.airtel.africa.regulatory.uae.config.properties.DbConnectionProperties;
import com.airtel.africa.regulatory.uae.config.properties.SyncSourceProperties;
import com.airtel.africa.regulatory.uae.model.StatusSyncJob;
import com.airtel.africa.regulatory.uae.util.JsonSupport;
import com.fasterxml.jackson.databind.JsonNode;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Writes a document's status into a table of the source system's own database (for example the ERP staging
 * table). It owns a small dedicated connection pool that is deliberately not a Spring bean of type
 * {@code DataSource}, so it can never be picked up by (or disturb) the application's own database wiring.
 *
 * <p>The UPDATE is built once at start-up from validated configuration; every value travels as a bind
 * parameter. The pool starts lazily, so ESB still boots when the source database is down: the failure then
 * shows up as a retried delivery, never as a failed JFC call.
 */
@Slf4j
public class DatabaseSourceNotifier implements SourceSystemNotifier, AutoCloseable {

    private final SyncSourceProperties config;
    private final HikariDataSource dataSource;
    private final JdbcTemplate jdbc;
    private final String sql;
    private final String uuidSql;
    private final List<Map.Entry<String, String>> sources;
    private final int errorMaxLength;

    public DatabaseSourceNotifier(String sourceName, SyncSourceProperties config, int errorMaxLength) {
        this.config = config;
        this.errorMaxLength = errorMaxLength;
        DbConnectionProperties db = config.db();
        HikariConfig hikari = new HikariConfig();
        hikari.setPoolName("uae-sync-" + sourceName);
        hikari.setJdbcUrl(db.url());
        hikari.setUsername(db.username());
        hikari.setPassword(db.password());
        if (StringUtils.hasText(db.driverClassName())) {
            hikari.setDriverClassName(db.driverClassName());
        }
        hikari.setMaximumPoolSize(db.maxPoolSize());
        hikari.setMinimumIdle(0);
        hikari.setConnectionTimeout(db.connectTimeout().toMillis());
        hikari.setInitializationFailTimeout(-1); // start even if the source database is down
        this.dataSource = new HikariDataSource(hikari);
        this.jdbc = new JdbcTemplate(dataSource);
        this.jdbc.setQueryTimeout((int) Math.max(1, db.queryTimeout().toSeconds()));

        List<String> sets = new ArrayList<>();
        this.sources = new ArrayList<>(config.columns().entrySet());
        for (Map.Entry<String, String> column : sources) {
            sets.add(column.getKey() + " = ?");
        }
        if (StringUtils.hasText(config.updatedAtColumn())) {
            sets.add(config.updatedAtColumn() + " = CURRENT_TIMESTAMP");
        }
        StringBuilder where = new StringBuilder(config.documentNoColumn() + " = ?");
        if (StringUtils.hasText(config.legalEntityColumn())) {
            where.append(" AND ").append(config.legalEntityColumn()).append(" = ?");
        }
        String update = "UPDATE " + config.table() + " SET " + String.join(", ", sets) + " WHERE ";
        this.sql = update + where;
        this.uuidSql = StringUtils.hasText(config.uuidColumn()) ? update + config.uuidColumn() + " = ?" : null;
        log.info("Status sync '{}' (database) ready: {}", sourceName, sql.replaceAll("\\s+", " "));
    }

    @Override
    public void notifyStatus(StatusSyncJob job) {
        List<Object> args = columnValues(job);
        args.add(job.documentNo());
        if (StringUtils.hasText(config.legalEntityColumn())) {
            args.add(job.legalEntityUnitCode());
        }
        int rows = update(sql, args);
        if (rows == 0) {
            throw NotificationFailure.retryable("Source system has no row for this document");
        }
    }

    @Override
    public void notifyByDocumentUuid(StatusSyncJob job) {
        if (uuidSql == null) {
            throw NotificationFailure.permanent("uuid-column is not configured, so the row cannot be found by "
                    + "JFC document id");
        }
        List<Object> args = columnValues(job);
        args.add(job.documentUuid());
        if (update(uuidSql, args) == 0) {
            throw NotificationFailure.permanent("Source system has no row with this JFC document id");
        }
    }

    private List<Object> columnValues(StatusSyncJob job) {
        JsonNode document = JsonSupport.firstDocument(job.jfcResponse()).orElse(null);
        List<Object> args = new ArrayList<>();
        for (Map.Entry<String, String> column : sources) {
            args.add(resolveColumnValue(column.getValue(), job, document));
        }
        return args;
    }

    private int update(String statement, List<Object> args) {
        try {
            return jdbc.update(statement, args.toArray());
        } catch (DataAccessException e) {
            throw NotificationFailure.retryable("Source database: " + e.getClass().getSimpleName() + ": "
                    + e.getMostSpecificCause().getMessage());
        }
    }

    /** {@code @name} is an ESB value; anything else is a dotted path in the JFC response document. */
    private String resolveColumnValue(String source, StatusSyncJob job, JsonNode document) {
        if (source.startsWith("@")) {
            String name = source.substring(1);
            String value = job.value(name, config.stateValues());
            return "error".equals(name) ? truncateError(value) : value;
        }
        return document == null ? null : JsonSupport.valueAt(document, source);
    }

    private String truncateError(String value) {
        return value == null || value.length() <= errorMaxLength ? value : value.substring(0, errorMaxLength);
    }

    @Override
    public void close() {
        dataSource.close();
    }
}
