package com.solorecord.solorecord_backend.events.model;

import java.time.Instant;
import java.util.UUID;

public record StaffReactivatedEvent(
        UUID eventId,
        Instant occurredAt,
        UUID staffId,
        UUID adminId,
        UUID facilityId
) {

    public static StaffReactivatedEvent of(UUID staffId, UUID adminId, UUID facilityId) {
        return new StaffReactivatedEvent(UUID.randomUUID(), Instant.now(), staffId, adminId, facilityId);
    }
}
