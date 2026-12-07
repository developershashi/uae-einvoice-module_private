package com.airtel.africa.regulatory.uae.service;

import com.airtel.africa.regulatory.uae.client.JfcClient;
import com.airtel.africa.regulatory.uae.client.JfcResponse;
import com.airtel.africa.regulatory.uae.client.JfcTechnicalException;
import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.persistence.TxnState;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Runs one attempt to submit a document to JFC and applies the consequences: records the result, schedules
 * a retry for a technical failure, or dead-letters the document when the retry budget is spent. Used for the
 * first attempt (from the API) and for every retry (from the worker), so both behave identically.
 */
@Slf4j
@Component
@ConditionalOnUaeEInvoice
public class SubmissionExecutor {

    /** One attempt to execute. */
    public record Attempt(String txnId, String sourceSystem, String legalEntityUnitCode, String correlationId,
                          String documentNo, String payload, int attemptNo, Instant firstAttemptAt) {
    }

    /**
     * Result of an attempt.
     *
     * @param response       JFC answer, null when JFC was not reached
     * @param retryScheduled true when a retry was scheduled
     * @param deadLettered   true when the document was dead-lettered
     */
    public record Result(Outcome outcome, JfcResponse response, boolean retryScheduled, boolean deadLettered) {
    }

    private final JfcClient jfc;
    private final OutcomeClassifier classifier;
    private final RetryPolicy retryPolicy;
    private final TxnStore store;
    private final AuditTrail audit;
    private final Clock clock;
    private final ObjectProvider<MeterRegistry> metrics;

    public SubmissionExecutor(JfcClient jfc, OutcomeClassifier classifier, RetryPolicy retryPolicy, TxnStore store,
                              AuditTrail audit, @Qualifier("uaeEInvoiceClock") Clock clock,
                              ObjectProvider<MeterRegistry> metrics) {
        this.jfc = jfc;
        this.classifier = classifier;
        this.retryPolicy = retryPolicy;
        this.store = store;
        this.audit = audit;
        this.clock = clock;
        this.metrics = metrics;
    }

    public Result execute(Attempt a) {
        Result called = callJfc(a);
        JfcResponse response = called.response();
        Outcome outcome = called.outcome();
        String body = response == null ? null : response.body();
        boolean retryScheduled = false;
        boolean deadLettered = false;
        try {
            switch (outcome.kind()) {
                case ACCEPTED -> store.markFinal(a.txnId(), TxnState.ACCEPTED, outcome, body);
                case REJECTED -> store.markFinal(a.txnId(), TxnState.REJECTED, outcome, body);
                case PLATFORM_ERROR -> store.markFinal(a.txnId(), TxnState.ERROR, outcome, body);
                case CREDENTIAL_ERROR -> {
                    log.error("ALERT JFC rejected the ESB credentials txn={} legalEntity={} corr={}", a.txnId(),
                            a.legalEntityUnitCode(), a.correlationId());
                    store.markFinal(a.txnId(), TxnState.ERROR, outcome, body);
                }
                case TECHNICAL -> {
                    Instant now = clock.instant();
                    Optional<Duration> delay = retryPolicy.nextDelay(a.attemptNo(), a.firstAttemptAt(), now);
                    if (delay.isPresent()) {
                        store.scheduleRetry(a.txnId(), outcome, body, now.plus(delay.get()));
                        retryScheduled = true;
                        audit.record(a.txnId(), a.correlationId(), a.sourceSystem(), a.legalEntityUnitCode(),
                                AuditTrail.RETRY_SCHEDULED, null,
                                "attempt=" + a.attemptNo() + " next in " + delay.get(), null);
                    } else {
                        store.markDead(a.txnId(), outcome, body);
                        deadLettered = true;
                        audit.record(a.txnId(), a.correlationId(), a.sourceSystem(), a.legalEntityUnitCode(),
                                AuditTrail.DEAD_LETTERED, null,
                                "retry budget spent after attempt " + a.attemptNo(), null);
                        log.error("ALERT dead-lettered txn={} legalEntity={} doc={} attempts={} corr={}: {}",
                                a.txnId(), a.legalEntityUnitCode(), a.documentNo(), a.attemptNo(),
                                a.correlationId(), outcome.detail());
                    }
                }
            }
        } catch (RuntimeException e) {
            // JFC already answered; the answer is not lost to the caller, only the local state is stale.
            log.error("ALERT could not record outcome={} txn={} legalEntity={} doc={} uuid={} corr={}",
                    outcome.kind(), a.txnId(), a.legalEntityUnitCode(), a.documentNo(), outcome.documentUuid(),
                    a.correlationId(), e);
        }

        log.info("Submit attempt txn={} corr={} source={} legalEntity={} doc={} attempt={} outcome={} http={} retry={} dead={}",
                a.txnId(), a.correlationId(), a.sourceSystem(), a.legalEntityUnitCode(), a.documentNo(),
                a.attemptNo(), outcome.kind(), outcome.httpStatus(), retryScheduled, deadLettered);
        metrics.ifAvailable(m -> m.counter("uae.einvoice.submit", "outcome", outcome.kind().name()).increment());
        if (deadLettered) {
            metrics.ifAvailable(m -> m.counter("uae.einvoice.dead_lettered").increment());
        }
        return new Result(outcome, response, retryScheduled, deadLettered);
    }

    /** Calls JFC once and classifies the answer; a connectivity failure becomes a TECHNICAL outcome. */
    private Result callJfc(Attempt a) {
        try {
            JfcResponse response = jfc.submit(a.legalEntityUnitCode(), a.payload());
            Outcome outcome = classifier.classify(response);
            audit.record(a.txnId(), a.correlationId(), a.sourceSystem(), a.legalEntityUnitCode(),
                    AuditTrail.JFC_EXCHANGE, response.status(), "attempt=" + a.attemptNo() + " " + outcome.detail(),
                    response.body());
            return new Result(outcome, response, false, false);
        } catch (JfcTechnicalException e) {
            audit.record(a.txnId(), a.correlationId(), a.sourceSystem(), a.legalEntityUnitCode(),
                    AuditTrail.JFC_UNREACHABLE, null, "attempt=" + a.attemptNo() + " " + e.getMessage(), null);
            return new Result(Outcome.technical(0, e.getMessage()), null, false, false);
        }
    }
}
