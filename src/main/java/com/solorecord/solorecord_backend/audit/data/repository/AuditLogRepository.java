package com.solorecord.solorecord_backend.audit.data.repository;

import com.solorecord.solorecord_backend.audit.data.model.AuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.repository.Repository;

import java.util.UUID;

/** Deliberately not a JpaRepository: the audit trail is written and read, never edited. */
public interface AuditLogRepository extends Repository<AuditLog, UUID>, JpaSpecificationExecutor<AuditLog> {

    AuditLog save(AuditLog auditLog);

    Page<AuditLog> findByPatientId(UUID patientId, Pageable pageable);

    Page<AuditLog> findByFacilityId(UUID facilityId, Pageable pageable);
}
