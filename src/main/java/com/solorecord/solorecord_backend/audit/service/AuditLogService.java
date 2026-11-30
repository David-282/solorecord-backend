package com.solorecord.solorecord_backend.audit.service;

import com.solorecord.solorecord_backend.audit.dto.response.AuditLogResponse;
import com.solorecord.solorecord_backend.audit.dto.response.PageResponse;

import java.time.LocalDateTime;
import java.util.UUID;

public interface AuditLogService {

    /** Joins the caller's transaction: if the audit write fails, the action fails with it. */
    void log(UUID actorUserId, String action, String entityType, UUID entityId,
             UUID patientId, UUID facilityId, String details);

    /**
     * Commits on its own. For entries about actions that are rolled back (a denied attempt throws),
     * which would otherwise take their own audit entry down with them.
     */
    void logInNewTransaction(UUID actorUserId, String action, String entityType, UUID entityId,
                             UUID patientId, UUID facilityId, String details);

    PageResponse<AuditLogResponse> forPatient(UUID patientId, int page, int size);

    PageResponse<AuditLogResponse> forFacility(UUID facilityId, int page, int size);

    PageResponse<AuditLogResponse> search(UUID patientId, UUID actorUserId, String action,
                                          LocalDateTime from, LocalDateTime to, int page, int size);
}
