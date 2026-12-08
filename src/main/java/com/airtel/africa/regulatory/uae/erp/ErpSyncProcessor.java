package com.airtel.africa.regulatory.uae.erp;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.properties.ErpSyncProperties;
import com.airtel.africa.regulatory.uae.config.properties.UaeEInvoiceProperties;
import com.airtel.africa.regulatory.uae.model.ErpJob;
import com.airtel.africa.regulatory.uae.model.TxnState;
import com.airtel.africa.regulatory.uae.persistence.TxnStore;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Copies JFC results into the source system's table, off the request path: a slow or unavailable source
 * database can therefore never slow down or fail a call to JFC. Rows are claimed one at a time with
 * {@code SKIP LOCKED} and leased, so several ESB instances are safe. Failures back off exponentially and,
 * when the attempts are spent, the row is marked FAILED and logged at ERROR for manual action.
 */
@Slf4j
@Component
@ConditionalOnUaeEInvoice
@ConditionalOnProperty(prefix = "uae.einvoice.erp-sync", name = "enabled", havingValue = "true")
public class ErpSyncProcessor implements SchedulingConfigurer {

    private final TxnStore store;
    private final ErpStatusWriter writer;
    private final ErpSyncProperties config;
    private final Clock clock;

    public ErpSyncProcessor(TxnStore store, ErpStatusWriter writer, UaeEInvoiceProperties properties,
                            @org.springframework.beans.factory.annotation.Qualifier("uaeEInvoiceClock") Clock clock) {
        this.store = store;
        this.writer = writer;
        this.config = properties.erpSync();
        this.clock = clock;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        registrar.addFixedDelayTask(this::processDue, config.pollInterval());
        log.info("ERP status sync worker runs every {} for source systems {}", config.pollInterval(),
                config.sourceSystems());
    }

    /** Processes up to {@code max-per-run} due rows. Never throws: the scheduler must keep running. */
    public void processDue() {
        int processed = 0;
        try {
            while (processed < config.maxPerRun()) {
                Optional<ErpJob> job = store.claimNextErpSync();
                if (job.isEmpty()) {
                    break;
                }
                processed++;
                sync(job.get());
            }
        } catch (RuntimeException e) {
            log.error("ERP sync run failed after {} row(s): {}", processed, e.toString(), e);
        }
        if (processed > 0) {
            log.info("ERP sync run finished: {} row(s) processed", processed);
        }
    }

    private void sync(ErpJob job) {
        MDC.put("correlationId", String.valueOf(job.correlationId()));
        try {
            int rows = writer.write(new ErpStatusWriter.Update(job.legalEntityUnitCode(), job.documentNo(),
                    stateValue(job.state()), job.complianceStatus(), job.deliveryStatus(), job.documentUuid(),
                    job.error()));
            if (rows == 0) {
                failed(job, "Source system has no row for this document");
            } else {
                store.markErpSynced(job);
                log.info("ERP status synced txn={} legalEntity={} doc={} state={} rows={}", job.txnId(),
                        job.legalEntityUnitCode(), job.documentNo(), job.state(), rows);
            }
        } catch (RuntimeException e) {
            failed(job, e.getClass().getSimpleName() + ": " + e.getMessage());
        } finally {
            MDC.remove("correlationId");
        }
    }

    private void failed(ErpJob job, String reason) {
        if (job.attemptNo() >= config.maxAttempts()) {
            log.error("ERP sync GAVE UP txn={} legalEntity={} doc={} after {} attempts: {}", job.txnId(),
                    job.legalEntityUnitCode(), job.documentNo(), job.attemptNo(), reason);
            store.markErpFailed(job, reason);
            return;
        }
        Duration delay = backoff(job.attemptNo());
        log.warn("ERP sync failed txn={} doc={} attempt={} retry in {}: {}", job.txnId(), job.documentNo(),
                job.attemptNo(), delay, reason);
        store.scheduleErpRetry(job, reason, clock.instant().plus(delay));
    }

    private Duration backoff(int attempt) {
        double exp = config.initialDelay().toMillis() * Math.pow(config.multiplier(), Math.max(0, attempt - 1));
        double capped = Math.min(exp, config.maxDelay().toMillis());
        double jitter = 0.9 + ThreadLocalRandom.current().nextDouble() * 0.2;
        return Duration.ofMillis(Math.max(1L, Math.round(capped * jitter)));
    }

    private String stateValue(TxnState state) {
        return config.stateValues().getOrDefault(state, state.name());
    }
}
