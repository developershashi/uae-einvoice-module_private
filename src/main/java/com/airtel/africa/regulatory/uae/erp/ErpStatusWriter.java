package com.airtel.africa.regulatory.uae.erp;

import com.airtel.africa.regulatory.uae.config.properties.ErpDbProperties;
import com.airtel.africa.regulatory.uae.config.properties.ErpSyncProperties;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * Writes a transaction's status into the source system's own table. It owns a small dedicated connection
 * pool that is deliberately not a Spring bean of type {@code DataSource}, so it can never be picked up by
 * (or disturb) the application's own database wiring.
 *
 * <p>The UPDATE is built once at start-up from validated configuration; every value travels as a bind
 * parameter. The pool starts lazily, so ESB still boots when the source database is down: the failure
 * then shows up as a retried sync, never as a failed JFC call.
 */
@Slf4j
public class ErpStatusWriter implements AutoCloseable {

    /** What to write. Null values are written as NULL only for columns that are configured. */
    public record Update(String legalEntityUnitCode, String documentNo, String state, String complianceStatus,
                         String deliveryStatus, String documentUuid, String error) {
    }

    private final HikariDataSource dataSource;
    private final JdbcTemplate jdbc;
    private final String sql;
    private final List<java.util.function.Function<Update, Object>> binders;
    private final int errorMaxLength;

    public ErpStatusWriter(ErpSyncProperties config) {
        ErpDbProperties db = config.db();
        HikariConfig hikari = new HikariConfig();
        hikari.setPoolName("uae-erp-sync");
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
        this.errorMaxLength = config.errorMaxLength();

        List<String> sets = new ArrayList<>();
        List<java.util.function.Function<Update, Object>> values = new ArrayList<>();
        add(sets, values, config.stateColumn(), Update::state);
        add(sets, values, config.complianceStatusColumn(), Update::complianceStatus);
        add(sets, values, config.deliveryStatusColumn(), Update::deliveryStatus);
        add(sets, values, config.documentUuidColumn(), Update::documentUuid);
        add(sets, values, config.errorColumn(), u -> truncate(u.error()));
        if (StringUtils.hasText(config.updatedAtColumn())) {
            sets.add(config.updatedAtColumn() + " = CURRENT_TIMESTAMP");
        }
        StringBuilder where = new StringBuilder(config.documentNoColumn() + " = ?");
        values.add(Update::documentNo);
        if (StringUtils.hasText(config.legalEntityColumn())) {
            where.append(" AND ").append(config.legalEntityColumn()).append(" = ?");
            values.add(Update::legalEntityUnitCode);
        }
        this.sql = "UPDATE " + config.table() + " SET " + String.join(", ", sets) + " WHERE " + where;
        this.binders = List.copyOf(values);
        log.info("ERP status sync ready: {}", sql.replaceAll("\\s+", " "));
    }

    private static void add(List<String> sets, List<java.util.function.Function<Update, Object>> values,
                            String column, java.util.function.Function<Update, Object> value) {
        if (StringUtils.hasText(column)) {
            sets.add(column + " = ?");
            values.add(value);
        }
    }

    /**
     * Updates the row for this document.
     *
     * @return number of rows changed (0 = the source system has no such row)
     */
    public int write(Update update) {
        Object[] args = binders.stream().map(b -> b.apply(update)).toArray();
        return jdbc.update(sql, args);
    }

    private String truncate(String value) {
        return value == null || value.length() <= errorMaxLength ? value : value.substring(0, errorMaxLength);
    }

    @Override
    public void close() {
        dataSource.close();
    }
}
