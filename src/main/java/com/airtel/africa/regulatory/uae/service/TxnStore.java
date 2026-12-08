package com.airtel.africa.regulatory.uae.service;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.UaeEInvoiceProperties;
import com.airtel.africa.regulatory.uae.exception.UaeException;
import com.airtel.africa.regulatory.uae.persistence.ErpSyncState;
import com.airtel.africa.regulatory.uae.persistence.TxnState;
import com.airtel.africa.regulatory.uae.persistence.UaeTransaction;
import com.airtel.africa.regulatory.uae.persistence.UaeTransactionRepository;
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

    /** A registered attempt. */
    public record Registration(String txnId, int attemptNo, Instant firstAttemptAt) {
    }

    /** An attempt claimed for retry, copied out so no entity leaves its transaction. */
    public record RetryJob(String txnId, String sourceSystem, String legalEntityUnitCode, String correlationId,
                           String documentNo, String payload, int attemptNo, Instant firstAttemptAt) {
    }

    /** A row whose status must be copied to the source system's database. */
    public record ErpJob(String txnId, String legalEntityUnitCode, String documentNo, String correlationId,
                         TxnState state, String complianceStatus, String deliveryStatus, String documentUuid,
                         String error, int attemptNo, Instant updatedAt) {
    }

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
    public Registration register(CallerContext ctx, String documentNo, String payload) {
        boolean check = properties.duplicate().checkEnabled();
        Optional<UaeTransaction> existing = repository.findByLegalEntityUnitCodeAndDocumentNo(
                ctx.legalEntityUnitCode(), documentNo);
        if (existing.isEmpty()) {
            try {
                return tx.execute(status -> insertNew(ctx, documentNo, payload));
            } catch (DataIntegrityViolationException race) {
                existing = repository.findByLegalEntityUnitCodeAndDocumentNo(ctx.legalEntityUnitCode(), documentNo);
                if (existing.isEmpty()) {
                    throw race;
                }
            }
        }
        String id = existing.get().getId();
        try {
            return tx.execute(status -> reopen(id, ctx, documentNo, payload, check));
        } catch (ObjectOptimisticLockingFailureException concurrent) {
            log.warn("Concurrent submission of legalEntity={} doc={} corr={}", ctx.legalEntityUnitCode(),
                    documentNo, ctx.correlationId());
            throw UaeException.duplicate(documentNo);
        }
    }

    private Registration insertNew(CallerContext ctx, String documentNo, String payload) {
        Instant now = clock.instant();
        UaeTransaction t = new UaeTransaction();
        t.setId(UUID.randomUUID().toString());
        t.setLegalEntityUnitCode(ctx.legalEntityUnitCode());
        t.setDocumentNo(documentNo);
        t.setCreatedAt(now);
        begin(t, ctx, payload, now);
        repository.saveAndFlush(t);
        return new Registration(t.getId(), t.getAttemptCount(), t.getFirstAttemptAt());
    }

    private Registration reopen(String id, CallerContext ctx, String documentNo, String payload, boolean check) {
        UaeTransaction t = repository.findById(id).orElseThrow();
        if (!DuplicatePolicy.mayResubmit(t.getState(), check)) {
            throw UaeException.duplicate(documentNo);
        }
        begin(t, ctx, payload, clock.instant());
        repository.saveAndFlush(t);
        return new Registration(t.getId(), t.getAttemptCount(), t.getFirstAttemptAt());
    }

    private void begin(UaeTransaction t, CallerContext ctx, String payload, Instant now) {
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
        t.setErpSyncState(null);
        t.setErpNextSyncAt(null);
        t.setErpSyncAttempts(0);
        t.setErpLastError(null);
        t.setUpdatedAt(now);
    }

    /** Records the final result of an attempt that is not retried. */
    public void markFinal(String txnId, TxnState state, Outcome outcome, String responseBody) {
        tx.executeWithoutResult(status -> {
            UaeTransaction t = repository.findById(txnId).orElseThrow();
            apply(t, state, outcome, responseBody);
            t.setNextAttemptAt(null);
            flagErpSync(t);
            repository.save(t);
        });
    }

    /** Records a technical failure and when to try again. */
    public void scheduleRetry(String txnId, Outcome outcome, String responseBody, Instant nextAttemptAt) {
        tx.executeWithoutResult(status -> {
            UaeTransaction t = repository.findById(txnId).orElseThrow();
            apply(t, TxnState.RETRY_PENDING, outcome, responseBody);
            t.setNextAttemptAt(nextAttemptAt);
            repository.save(t);
        });
    }

    /** Dead-letters a document whose retry budget is spent. */
    public void markDead(String txnId, Outcome outcome, String responseBody) {
        markFinal(txnId, TxnState.DEAD, outcome, responseBody);
    }

    private void apply(UaeTransaction t, TxnState state, Outcome o, String responseBody) {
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
    public Optional<RetryJob> claimNextDue() {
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
    public void recordStatus(String legalEntityUnitCode, String documentUuid, String compliance, String delivery) {
        tx.executeWithoutResult(status -> repository
                .findByLegalEntityUnitCodeAndDocumentUuid(legalEntityUnitCode, documentUuid)
                .forEach(t -> {
                    t.setComplianceStatus(truncate(compliance, 32));
                    t.setDeliveryStatus(truncate(delivery, 32));
                    t.setUpdatedAt(clock.instant());
                    flagErpSync(t);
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
    public int recordCallbackStatus(String documentUuid, String compliance, String delivery) {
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
                    flagErpSync(t);
                    repository.save(t);
                }
            }
            return rows.size();
        });
        return found == null ? 0 : found;
    }

    /** Queues a copy of this row's status to the source system, when that is configured for its source. */
    private void flagErpSync(UaeTransaction t) {
        if (!properties.erpSync().appliesTo(t.getSourceSystem())) {
            return;
        }
        t.setErpSyncState(ErpSyncState.PENDING);
        t.setErpSyncAttempts(0);
        t.setErpNextSyncAt(clock.instant());
        t.setErpLastError(null);
    }

    /** Claims the next status copy for this instance and leases it. */
    public Optional<ErpJob> claimNextErpSync() {
        Optional<ErpJob> job = tx.execute(status -> {
            Instant now = clock.instant();
            return repository.lockNextErpSync(now).map(t -> {
                t.setErpSyncAttempts(t.getErpSyncAttempts() + 1);
                t.setErpNextSyncAt(now.plus(properties.erpSync().lease()));
                // updatedAt is left alone: it is the version of the data the job carries
                repository.save(t);
                return new ErpJob(t.getId(), t.getLegalEntityUnitCode(), t.getDocumentNo(), t.getCorrelationId(),
                        t.getState(), t.getComplianceStatus(), t.getDeliveryStatus(), t.getDocumentUuid(),
                        t.getLastError(), t.getErpSyncAttempts(), t.getUpdatedAt());
            });
        });
        return job == null ? Optional.empty() : job;
    }

    /**
     * Marks the copy done, unless the row changed while it was being written: then it stays pending so the
     * newer status is copied as well.
     */
    public void markErpSynced(ErpJob job) {
        tx.executeWithoutResult(status -> repository.findById(job.txnId()).ifPresent(t -> {
            if (t.getUpdatedAt().equals(job.updatedAt())) {
                t.setErpSyncState(ErpSyncState.DONE);
                t.setErpNextSyncAt(null);
                t.setErpLastError(null);
            } else {
                t.setErpSyncAttempts(0);
                t.setErpNextSyncAt(clock.instant());
            }
            repository.save(t);
        }));
    }

    public void scheduleErpRetry(ErpJob job, String reason, Instant next) {
        tx.executeWithoutResult(status -> repository.findById(job.txnId()).ifPresent(t -> {
            t.setErpNextSyncAt(next);
            t.setErpLastError(truncate(reason, 500));
            repository.save(t);
        }));
    }

    public void markErpFailed(ErpJob job, String reason) {
        tx.executeWithoutResult(status -> repository.findById(job.txnId()).ifPresent(t -> {
            t.setErpSyncState(ErpSyncState.FAILED);
            t.setErpNextSyncAt(null);
            t.setErpLastError(truncate(reason, 500));
            repository.save(t);
        }));
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
