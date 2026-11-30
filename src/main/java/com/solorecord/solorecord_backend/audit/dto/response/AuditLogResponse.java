package com.solorecord.solorecord_backend.audit.dto.response;

import java.time.LocalDateTime;
import java.util.UUID;

public record AuditLogResponse(
        UUID id,
        UUID actorUserId,
        String actorName,
        String action,
        String entityType,
        UUID entityId,
        UUID patientId,
        UUID facilityId,
        String facilityName,
        LocalDateTime timestamp,
        String details
) {
}
