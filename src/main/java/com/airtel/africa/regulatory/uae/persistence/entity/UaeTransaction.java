package com.airtel.africa.regulatory.uae.persistence.entity;

import com.airtel.africa.regulatory.uae.model.StatusSyncState;
import com.airtel.africa.regulatory.uae.model.TxnState;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * One invoice handed to ESB for JFC, keyed by (legal entity unit, DocumentNo). Holds the original request
 * (needed to retry and to replay from the dead-letter state) and the current state. The unique key makes the
 * duplicate check atomic across ESB instances. Rows are also the dead-letter store (state {@code DEAD}).
 */
@Entity
@Table(name = "uae_einvoice_txn",
        uniqueConstraints = @UniqueConstraint(name = "uk_uae_einvoice_txn_entity_document_no",
                columnNames = {"legal_entity_unit_code", "document_no"}),
        indexes = {
                @Index(name = "ix_uae_txn_state_next_attempt", columnList = "state,next_attempt_at"),
                @Index(name = "ix_uae_txn_entity_document_uuid", columnList = "legal_entity_unit_code,document_uuid"),
                @Index(name = "ix_uae_txn_document_uuid", columnList = "document_uuid"),
                @Index(name = "ix_uae_txn_sync_state_next", columnList = "sync_state,next_sync_at")})
@Getter
@Setter
@NoArgsConstructor
public class UaeTransaction {

    @Id
    @Column(name = "id", length = 36, nullable = false, updatable = false)
    private String id;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "source_system", length = 64, nullable = false)
    private String sourceSystem;

    @Column(name = "legal_entity_unit_code", length = 64, nullable = false, updatable = false)
    private String legalEntityUnitCode;

    @Column(name = "document_no", length = 255, nullable = false, updatable = false)
    private String documentNo;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Column(name = "document_uuid", length = 64)
    private String documentUuid;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", length = 16, nullable = false)
    private TxnState state;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "first_attempt_at", nullable = false)
    private Instant firstAttemptAt;

    /** Next retry time, or the lease expiry while an attempt is running. */
    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "last_http_status")
    private Integer lastHttpStatus;

    @Column(name = "last_error", length = 1000)
    private String lastError;

    @Column(name = "compliance_status", length = 32)
    private String complianceStatus;

    @Column(name = "delivery_status", length = 32)
    private String deliveryStatus;

    @Column(name = "request_payload", columnDefinition = "text", nullable = false)
    private String requestPayload;

    @Column(name = "last_response", columnDefinition = "text")
    private String lastResponse;

    /** Status copy into the source system: see {@link StatusSyncState}. Null = nothing to sync. */
    @Enumerated(EnumType.STRING)
    @Column(name = "sync_state", length = 12)
    private StatusSyncState syncState;

    @Column(name = "sync_attempts", nullable = false)
    private int syncAttempts;

    /** When the next sync attempt is due, or the lease expiry while one is running. */
    @Column(name = "next_sync_at")
    private Instant nextSyncAt;

    @Column(name = "last_sync_error", length = 500)
    private String lastSyncError;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
