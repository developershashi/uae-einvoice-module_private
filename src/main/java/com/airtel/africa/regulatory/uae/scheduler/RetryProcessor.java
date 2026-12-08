package com.airtel.africa.regulatory.uae.scheduler;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.properties.UaeEInvoiceProperties;
import com.airtel.africa.regulatory.uae.model.Attempt;
import com.airtel.africa.regulatory.uae.model.RetryJob;
import com.airtel.africa.regulatory.uae.persistence.TxnStore;
import com.airtel.africa.regulatory.uae.service.engine.SubmissionExecutor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Executes due retries. Rows are claimed one at a time with {@code SKIP LOCKED} and leased, so any number
 * of ESB instances can run this safely and a crashed instance's attempt is picked up again after the lease.
 */
@Slf4j
@Component
@ConditionalOnUaeEInvoice
public class RetryProcessor {

    private final TxnStore store;
    private final SubmissionExecutor executor;
    private final int maxPerRun;

    public RetryProcessor(TxnStore store, SubmissionExecutor executor, UaeEInvoiceProperties properties) {
        this.store = store;
        this.executor = executor;
        this.maxPerRun = properties.retry().maxPerRun();
    }

    /** Processes up to {@code max-per-run} due attempts. Never throws: the scheduler must keep running. */
    public void retryDueSubmissions() {
        int processed = 0;
        try {
            while (processed < maxPerRun) {
                Optional<RetryJob> job = store.claimNextDueRetry();
                if (job.isEmpty()) {
                    break;
                }
                processed++;
                retryOne(job.get());
            }
        } catch (RuntimeException e) {
            log.error("Retry run failed after {} attempt(s): {}", processed, e.toString(), e);
        }
        if (processed > 0) {
            log.info("Retry run finished: {} attempt(s) processed", processed);
        }
    }

    private void retryOne(RetryJob job) {
        MDC.put("correlationId", String.valueOf(job.correlationId()));
        try {
            log.info("Retrying txn={} legalEntity={} doc={} attempt={}", job.txnId(), job.legalEntityUnitCode(),
                    job.documentNo(), job.attemptNo());
            executor.attemptSubmission(new Attempt(job.txnId(), job.sourceSystem(),
                    job.legalEntityUnitCode(), job.correlationId(), job.documentNo(), job.payload(),
                    job.attemptNo(), job.firstAttemptAt()));
        } catch (RuntimeException e) {
            // The lease expires and the attempt is claimed again; one bad row must not stop the others.
            log.error("Retry of txn={} failed unexpectedly: {}", job.txnId(), e.toString(), e);
        } finally {
            MDC.remove("correlationId");
        }
    }
}
