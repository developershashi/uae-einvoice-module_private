package com.airtel.africa.regulatory.uae.persistence.repository;

import com.airtel.africa.regulatory.uae.persistence.entity.UaeTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface UaeTransactionRepository extends JpaRepository<UaeTransaction, String> {

    Optional<UaeTransaction> findByLegalEntityUnitCodeAndDocumentNo(String legalEntityUnitCode, String documentNo);

    List<UaeTransaction> findByLegalEntityUnitCodeAndDocumentUuid(String legalEntityUnitCode, String documentUuid);

    /** JFC callbacks carry only the document id, which is unique across legal entities. */
    List<UaeTransaction> findByDocumentUuid(String documentUuid);

    /**
     * Locks and returns the next attempt that is due: a pending retry, or an attempt whose lease expired
     * (instance crashed mid-call). {@code SKIP LOCKED} lets several ESB instances work in parallel without
     * ever taking the same row. Must run inside a transaction.
     */
    @Query(value = """
            SELECT * FROM uae_einvoice_txn
             WHERE state IN ('RETRY_PENDING', 'RETRYING', 'SUBMITTING')
               AND next_attempt_at <= :now
             ORDER BY next_attempt_at
             LIMIT 1
               FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<UaeTransaction> lockNextDue(@Param("now") Instant now);

    /**
     * Locks and returns the next row whose status must be copied to the source system's database. Same
     * {@code SKIP LOCKED} pattern as {@link #lockNextDue}. Must run inside a transaction.
     */
    @Query(value = """
            SELECT * FROM uae_einvoice_txn
             WHERE erp_sync_state = 'PENDING'
               AND erp_next_sync_at <= :now
             ORDER BY erp_next_sync_at
             LIMIT 1
               FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    Optional<UaeTransaction> lockNextErpSync(@Param("now") Instant now);
}
