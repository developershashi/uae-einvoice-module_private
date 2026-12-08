package com.airtel.africa.regulatory.uae.persistence;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.properties.UaeEInvoiceProperties;
import com.airtel.africa.regulatory.uae.exception.UaeException;
import com.airtel.africa.regulatory.uae.model.CallerContext;
import com.airtel.africa.regulatory.uae.model.StatusSyncJob;
import com.airtel.africa.regulatory.uae.model.StatusSyncState;
import com.airtel.africa.regulatory.uae.model.Outcome;
import com.airtel.africa.regulatory.uae.model.Registration;
import com.airtel.africa.regulatory.uae.model.RetryJob;
import com.airtel.africa.regulatory.uae.model.TxnState;
import com.airtel.africa.regulatory.uae.persistence.entity.UaeTransaction;
import com.airtel.africa.regulatory.uae.persistence.repository.UaeTransactionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * All state changes of {@link UaeTransaction}. Each method is one short database transaction; no
 * transaction is ever held open across a call to JFC. Concurrency is handled by the unique key (duplicate
 * race), the optimistic version (two writers) and {@code SKIP LOCKED} (retry claiming).
 */
@Slf4j
@Component
@ConditionalOnUaeEInvoice
public class TxnStore {

    private final UaeTransactionRepository repository;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final UaeEInvoiceProperties properties;

    public TxnStore(UaeTransactionRepository repository, PlatformTransactionManager transactionManager,
                    @Qualifier("uaeEInvoiceClock") Clock clock, UaeEInvoiceProperties properties) {
        this.repository = repository;
        this.tx = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.properties = properties;
    }

    /**
     * Registers a submission and marks it {@code SUBMITTING}. Creates the row, or re-opens a document that
     * may be corrected and resent. Throws {@link UaeException#duplicate(String)} when it may not.
     */
    public Registration registerSubmission(CallerContext ctx, String documentNo, String payload) {
        boolean check = properties.duplicate().checkEnabled();
        Optional<UaeTransaction> existing = repository.findByLegalEntityUnitCodeAndDocumentNo(
                ctx.legalEntityUnitCode(), documentNo);
        if (existing.isEmpty()) {
            try {
                return tx.execute(status -> createTransaction(ctx, documentNo, payload));
            } catch (DataIntegrityViolationException race) {
                existing = repository.findByLegalEntityUnitCodeAndDocumentNo(ctx.legalEntityUnitCode(), documentNo);
                if (existing.isEmpty()) {
                    throw race;
                }
            }
        }
        String id = existing.get().getId();
        try {
            return tx.execute(status -> reopenForResubmission(id, ctx, documentNo, payload, check));
        } catch (ObjectOptimisticLockingFailureException concurrent) {
            log.warn("Concurrent submission of legalEntity={} doc={} corr={}", ctx.legalEntityUnitCode(),
                    documentNo, ctx.correlationId());
            throw UaeException.duplicate(documentNo);
        }
    }

    private Registration createTransaction(CallerContext ctx, String documentNo, String payload) {
        Instant now = clock.instant();
        UaeTransaction t = new UaeTransaction();
        t.setId(UUID.randomUUID().toString());
        t.setLegalEntityUnitCode(ctx.legalEntityUnitCode());
        t.setDocumentNo(documentNo);
        t.setCreatedAt(now);
        resetForNewSubmission(t, ctx, payload, now);
        repository.saveAndFlush(t);
        return new Registration(t.getId(), t.getAttemptCount(), t.getFirstAttemptAt());
    }

    private Registration reopenForResubmission(String id, CallerContext ctx, String documentNo, String payload, boolean check) {
        UaeTransaction t = repository.findById(id).orElseThrow();
        if (!t.getState().mayResubmit(check)) {
            throw UaeException.duplicate(documentNo);
        }
        resetForNewSubmission(t, ctx, payload, clock.instant());
        repository.saveAndFlush(t);
        return new Registration(t.getId(), t.getAttemptCount(), t.getFirstAttemptAt());
    }

    private void resetForNewSubmission(UaeTransaction t, CallerContext ctx, String payload, Instant now) {
        t.setSourceSystem(ctx.sourceSystem());
        t.setCorrelationId(ctx.correlationId());
        t.setRequestPayload(payload);
        t.setState(TxnState.SUBMITTING);
        t.setAttemptCount(1);
        t.setFirstAttemptAt(now);
        t.setNextAttemptAt(now.plus(properties.retry().lease()));
        t.setDocumentUuid(null);
        t.setComplianceStatus(null);
        t.setDeliveryStatus(null);
        t.setLastHttpStatus(null);
        t.setLastError(null);
        t.setLastResponse(null);
        t.setSyncState(null);
        t.setNextSyncAt(null);
        t.setSyncAttempts(0);
        t.setLastSyncError(null);
        t.setUpdatedAt(now);
    }

    /** Records the final result of an attempt that is not retried. */
    public void recordFinalOutcome(String txnId, TxnState state, Outcome outcome, String responseBody) {
        tx.executeWithoutResult(status -> {
            UaeTransaction t = repository.findById(txnId).orElseThrow();
            applyOutcome(t, state, outcome, responseBody);
            t.setNextAttemptAt(null);
            queueStatusSync(t);
            repository.save(t);
        });
    }

    /** Records a technical failure and when to try again. */
    public void scheduleRetry(String txnId, Outcome outcome, String responseBody, Instant nextAttemptAt) {
        tx.executeWithoutResult(status -> {
            UaeTransaction t = repository.findById(txnId).orElseThrow();
            applyOutcome(t, TxnState.RETRY_PENDING, outcome, responseBody);
            t.setNextAttemptAt(nextAttemptAt);
            repository.save(t);
        });
    }

    /** Dead-letters a document whose retry budget is spent. */
    public void moveToDeadLetter(String txnId, Outcome outcome, String responseBody) {
        recordFinalOutcome(txnId, TxnState.DEAD, outcome, responseBody);
    }

    private void applyOutcome(UaeTransaction t, TxnState state, Outcome o, String responseBody) {
        t.setState(state);
        t.setLastHttpStatus(o.httpStatus() == 0 ? null : o.httpStatus());
        t.setLastError(state == TxnState.ACCEPTED ? null : truncate(o.detail(), 1000));
        if (o.documentUuid() != null) {
            t.setDocumentUuid(o.documentUuid());
        }
        t.setComplianceStatus(truncate(o.complianceStatus(), 32));
        t.setDeliveryStatus(truncate(o.deliveryStatus(), 32));
        t.setLastResponse(responseBody);
        t.setUpdatedAt(clock.instant());
    }

    /**
     * Claims the next due attempt for this instance: a pending retry, or an attempt whose lease expired
     * because an instance died mid-call. Counts the attempt and leases the row.
     */
    public Optional<RetryJob> claimNextDueRetry() {
        Optional<RetryJob> job = tx.execute(status -> {
            Instant now = clock.instant();
            return repository.lockNextDue(now).map(t -> {
                t.setState(TxnState.RETRYING);
                t.setAttemptCount(t.getAttemptCount() + 1);
                t.setNextAttemptAt(now.plus(properties.retry().lease()));
                t.setUpdatedAt(now);
                return new RetryJob(t.getId(), t.getSourceSystem(), t.getLegalEntityUnitCode(),
                        t.getCorrelationId(), t.getDocumentNo(), t.getRequestPayload(), t.getAttemptCount(),
                        t.getFirstAttemptAt());
            });
        });
        return job == null ? Optional.empty() : job;
    }

    /** Best effort: remembers the latest status JFC reported for a document. */
    public void recordStatusFromStatusApi(String legalEntityUnitCode, String documentUuid, String compliance, String delivery) {
        tx.executeWithoutResult(status -> repository
                .findByLegalEntityUnitCodeAndDocumentUuid(legalEntityUnitCode, documentUuid)
                .forEach(t -> {
                    t.setComplianceStatus(truncate(compliance, 32));
                    t.setDeliveryStatus(truncate(delivery, 32));
                    t.setUpdatedAt(clock.instant());
                    queueStatusSync(t);
                    repository.save(t);
                }));
    }

    /**
     * Applies the status JFC reported in a callback to every row with this JFC document id (normally one).
     * Only values that are present and different are written, so a repeated callback changes nothing and a
     * callback that omits a block never wipes a known status. A changed row is queued for the source system.
     *
     * @return number of rows found for the document id (0 = unknown document)
     */
    public int applyCallbackStatus(String documentUuid, String compliance, String delivery) {
        Integer found = tx.execute(status -> {
            List<UaeTransaction> rows = repository.findByDocumentUuid(documentUuid);
            for (UaeTransaction t : rows) {
                boolean changed = false;
                String newCompliance = truncate(compliance, 32);
                if (newCompliance != null && !newCompliance.equals(t.getComplianceStatus())) {
                    t.setComplianceStatus(newCompliance);
                    changed = true;
                }
                String newDelivery = truncate(delivery, 32);
                if (newDelivery != null && !newDelivery.equals(t.getDeliveryStatus())) {
                    t.setDeliveryStatus(newDelivery);
                    changed = true;
                }
                if (changed) {
                    t.setUpdatedAt(clock.instant());
                    queueStatusSync(t);
                    repository.save(t);
                }
            }
            return rows.size();
        });
        return found == null ? 0 : found;
    }

    /** Queues delivery of this row's status to its source system, when that is configured for the source. */
    private void queueStatusSync(UaeTransaction t) {
        if (!properties.statusSync().appliesTo(t.getSourceSystem())) {
            return;
        }
        t.setSyncState(StatusSyncState.PENDING);
        t.setSyncAttempts(0);
        t.setNextSyncAt(clock.instant());
        t.setLastSyncError(null);
    }

    /** Claims the next status delivery for this instance and leases it. */
    public Optional<StatusSyncJob> claimNextStatusSync() {
        Optional<StatusSyncJob> job = tx.execute(status -> {
            Instant now = clock.instant();
            return repository.lockNextSync(now).map(t -> {
                t.setSyncAttempts(t.getSyncAttempts() + 1);
                t.setNextSyncAt(now.plus(properties.statusSync().lease()));
                // updatedAt is left alone: it is the version of the data the job carries
                repository.save(t);
                return new StatusSyncJob(t.getId(), t.getSourceSystem(), t.getLegalEntityUnitCode(), t.getDocumentNo(),
                        t.getCorrelationId(), t.getState(), t.getComplianceStatus(), t.getDeliveryStatus(),
                        t.getDocumentUuid(), t.getLastError(), t.getLastResponse(), t.getSyncAttempts(),
                        t.getUpdatedAt());
            });
        });
        return job == null ? Optional.empty() : job;
    }

    /**
     * Marks the delivery done, unless the row changed while it was being delivered: then it stays pending so
     * the newer status is delivered as well.
     */
    public void markStatusSynced(StatusSyncJob job) {
        tx.executeWithoutResult(status -> repository.findById(job.txnId()).ifPresent(t -> {
            if (t.getUpdatedAt().equals(job.updatedAt())) {
                t.setSyncState(StatusSyncState.DONE);
                t.setNextSyncAt(null);
                t.setLastSyncError(null);
            } else {
                t.setSyncAttempts(0);
                t.setNextSyncAt(clock.instant());
            }
            repository.save(t);
        }));
    }

    public void scheduleStatusSyncRetry(StatusSyncJob job, String reason, Instant next) {
        tx.executeWithoutResult(status -> repository.findById(job.txnId()).ifPresent(t -> {
            t.setNextSyncAt(next);
            t.setLastSyncError(truncate(reason, 500));
            repository.save(t);
        }));
    }

    public void markStatusSyncFailed(StatusSyncJob job, String reason) {
        tx.executeWithoutResult(status -> repository.findById(job.txnId()).ifPresent(t -> {
            t.setSyncState(StatusSyncState.FAILED);
            t.setNextSyncAt(null);
            t.setLastSyncError(truncate(reason, 500));
            repository.save(t);
        }));
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
