package com.airtel.africa.regulatory.uae.service;

import com.airtel.africa.regulatory.uae.config.ConditionalOnUaeEInvoice;
import com.airtel.africa.regulatory.uae.config.UaeEInvoiceProperties;
import com.airtel.africa.regulatory.uae.persistence.UaeAuditLog;
import com.airtel.africa.regulatory.uae.persistence.UaeAuditLogRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Writes the audit trail. Failing to audit is logged but never fails or slows the business call by
 * throwing. Bodies are stored only when {@code uae.einvoice.audit.store-bodies} is true.
 */
@Slf4j
@Component
@ConditionalOnUaeEInvoice
public class AuditTrail {

    /** Audit event names. */
    public static final String SOURCE_REQUEST = "SOURCE_REQUEST";
    public static final String JFC_EXCHANGE = "JFC_EXCHANGE";
    public static final String JFC_UNREACHABLE = "JFC_UNREACHABLE";
    public static final String RETRY_SCHEDULED = "RETRY_SCHEDULED";
    public static final String DEAD_LETTERED = "DEAD_LETTERED";
    public static final String STATUS_CALL = "STATUS_CALL";
    public static final String RECEIVED_CALL = "RECEIVED_CALL";
    public static final String CALLBACK_RECEIVED = "CALLBACK_RECEIVED";
    public static final String CALLBACK_UNKNOWN = "CALLBACK_UNKNOWN";

    private final UaeAuditLogRepository repository;
    private final Clock clock;
    private final boolean storeBodies;

    public AuditTrail(UaeAuditLogRepository repository, @Qualifier("uaeEInvoiceClock") Clock clock,
                      UaeEInvoiceProperties properties) {
        this.repository = repository;
        this.clock = clock;
        this.storeBodies = properties.audit().storeBodies();
    }

    public void record(String txnId, String correlationId, String sourceSystem, String legalEntityUnitCode,
                       String event, Integer httpStatus, String detail, String payload) {
        try {
            UaeAuditLog entry = new UaeAuditLog();
            entry.setTxnId(txnId);
            entry.setCorrelationId(correlationId);
            entry.setSourceSystem(sourceSystem);
            entry.setLegalEntityUnitCode(legalEntityUnitCode);
            entry.setEvent(event);
            entry.setHttpStatus(httpStatus);
            entry.setDetail(detail == null || detail.length() <= 1000 ? detail : detail.substring(0, 1000));
            entry.setPayload(storeBodies ? payload : null);
            entry.setCreatedAt(clock.instant());
            repository.save(entry);
        } catch (RuntimeException e) {
            log.error("Audit write failed event={} corr={} txn={}: {}", event, correlationId, txnId, e.toString());
        }
    }
}
