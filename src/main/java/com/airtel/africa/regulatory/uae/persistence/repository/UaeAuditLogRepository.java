package com.airtel.africa.regulatory.uae.persistence.repository;

import com.airtel.africa.regulatory.uae.persistence.entity.UaeAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UaeAuditLogRepository extends JpaRepository<UaeAuditLog, Long> {
}
