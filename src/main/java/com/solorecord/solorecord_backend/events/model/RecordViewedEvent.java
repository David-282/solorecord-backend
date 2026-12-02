package com.solorecord.solorecord_backend.events.model;

import java.time.Instant;
import java.util.UUID;

public record RecordViewedEvent(
        UUID eventId,
        Instant occurredAt,
        UUID viewerId,
        UUID patientId,
        UUID facilityId,
        String recordType
) {

    public static RecordViewedEvent of(UUID viewerId, UUID patientId, UUID facilityId, String recordType) {
        return new RecordViewedEvent(UUID.randomUUID(), Instant.now(), viewerId, patientId, facilityId, recordType);
    }
}
