package com.airtel.africa.regulatory.uae.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * Append-only audit record: source requests, JFC exchanges, retry and dead-letter events. Written on a
 * best-effort basis and never allowed to fail the business call.
 */
@Entity
@Table(name = "uae_einvoice_audit",
        indexes = {
                @Index(name = "ix_uae_audit_txn_id", columnList = "txn_id"),
                @Index(name = "ix_uae_audit_correlation_id", columnList = "correlation_id")})
@Getter
@Setter
@NoArgsConstructor
public class UaeAuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "txn_id", length = 36)
    private String txnId;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Column(name = "source_system", length = 64)
    private String sourceSystem;

    @Column(name = "legal_entity_unit_code", length = 64)
    private String legalEntityUnitCode;

    @Column(name = "event", length = 32, nullable = false)
    private String event;

    @Column(name = "http_status")
    private Integer httpStatus;

    @Column(name = "detail", length = 1000)
    private String detail;

    @Column(name = "payload", columnDefinition = "text")
    private String payload;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
