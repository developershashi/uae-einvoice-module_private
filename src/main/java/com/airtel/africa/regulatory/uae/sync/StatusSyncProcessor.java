package com.airtel.africa.regulatory.uae.sync;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.properties.StatusSyncProperties;
import com.airtel.africa.regulatory.uae.config.properties.UaeEInvoiceProperties;
import com.airtel.africa.regulatory.uae.model.SyncJob;
import com.airtel.africa.regulatory.uae.persistence.TxnStore;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Delivers document status to the source systems (ERP database, SV API...), off the request path: a slow or
 * unavailable source system can therefore never slow down or fail a call to JFC. One worker serves every source;
 * the sink is chosen by the {@code source_system} stored on the transaction. Rows are claimed one at a time with
 * {@code SKIP LOCKED} and leased, so several ESB instances are safe. Failures back off exponentially and, when
 * the attempts are spent (or the source system rejects the data for good), the row is marked FAILED and logged
 * at ERROR for manual action.
 */
@Slf4j
@Component
@ConditionalOnUaeEInvoice
public class StatusSyncProcessor implements SchedulingConfigurer {

    private final TxnStore store;
    private final StatusSinks sinks;
    private final StatusSyncProperties config;
    private final Clock clock;

    public StatusSyncProcessor(TxnStore store, StatusSinks sinks, UaeEInvoiceProperties properties,
                               @Qualifier("uaeEInvoiceClock") Clock clock) {
        this.store = store;
        this.sinks = sinks;
        this.config = properties.statusSync();
        this.clock = clock;
    }

    @Override
    public void configureTasks(ScheduledTaskRegistrar registrar) {
        if (!config.anyEnabled()) {
            log.info("UAE status sync to source systems is OFF (no source enabled)");
            return;
        }
        registrar.addFixedDelayTask(this::processDue, config.pollInterval());
        log.info("UAE status sync worker runs every {} for source systems {}", config.pollInterval(),
                config.sources().entrySet().stream().filter(e -> e.getValue().enabled())
                        .map(java.util.Map.Entry::getKey).toList());
    }

    /** Processes up to {@code max-per-run} due rows. Never throws: the scheduler must keep running. */
    public void processDue() {
        int processed = 0;
        try {
            while (processed < config.maxPerRun()) {
                Optional<SyncJob> job = store.claimNextSync();
                if (job.isEmpty()) {
                    break;
                }
                processed++;
                sync(job.get());
            }
        } catch (RuntimeException e) {
            log.error("Status sync run failed after {} row(s): {}", processed, e.toString(), e);
        }
        if (processed > 0) {
            log.info("Status sync run finished: {} row(s) processed", processed);
        }
    }

    private void sync(SyncJob job) {
        MDC.put("correlationId", String.valueOf(job.correlationId()));
        try {
            Optional<StatusSink> sink = sinks.forSource(job.sourceSystem());
            if (sink.isEmpty()) {
                failed(job, "No status sync is configured for source system " + job.sourceSystem(), true);
                return;
            }
            sink.get().deliver(job);
            store.markSynced(job);
            log.info("Status synced txn={} source={} legalEntity={} doc={} state={}", job.txnId(),
                    job.sourceSystem(), job.legalEntityUnitCode(), job.documentNo(), job.state());
        } catch (SyncFailure e) {
            failed(job, e.getMessage(), e.permanent());
        } catch (RuntimeException e) {
            failed(job, e.getClass().getSimpleName() + ": " + e.getMessage(), false);
        } finally {
            MDC.remove("correlationId");
        }
    }

    private void failed(SyncJob job, String reason, boolean permanent) {
        if (permanent || job.attemptNo() >= config.maxAttempts()) {
            log.error("Status sync GAVE UP txn={} source={} legalEntity={} doc={} after {} attempt(s): {}",
                    job.txnId(), job.sourceSystem(), job.legalEntityUnitCode(), job.documentNo(), job.attemptNo(),
                    reason);
            store.markSyncFailed(job, reason);
            return;
        }
        Duration delay = backoff(job.attemptNo());
        log.warn("Status sync failed txn={} source={} doc={} attempt={} retry in {}: {}", job.txnId(),
                job.sourceSystem(), job.documentNo(), job.attemptNo(), delay, reason);
        store.scheduleSyncRetry(job, reason, clock.instant().plus(delay));
    }

    private Duration backoff(int attempt) {
        double exp = config.initialDelay().toMillis() * Math.pow(config.multiplier(), Math.max(0, attempt - 1));
        double capped = Math.min(exp, config.maxDelay().toMillis());
        double jitter = 0.9 + ThreadLocalRandom.current().nextDouble() * 0.2;
        return Duration.ofMillis(Math.max(1L, Math.round(capped * jitter)));
    }
}
