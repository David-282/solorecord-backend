package com.solorecord.solorecord_backend.events.model;

import java.time.Instant;
import java.util.UUID;

public record AccessAttemptDeniedEvent(
        UUID eventId,
        Instant occurredAt,
        UUID doctorId,
        UUID patientId,
        UUID facilityId,
        String attempted
) {

    public static AccessAttemptDeniedEvent of(UUID doctorId, UUID patientId, UUID facilityId, String attempted) {
        return new AccessAttemptDeniedEvent(UUID.randomUUID(), Instant.now(), doctorId, patientId, facilityId, attempted);
    }
}
