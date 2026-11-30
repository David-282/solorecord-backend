package com.solorecord.solorecord_backend.events.model;

import java.time.Instant;
import java.util.UUID;

public record StaffDeactivatedEvent(
        UUID eventId,
        Instant occurredAt,
        UUID staffId,
        UUID adminId,
        UUID facilityId
) {

    public static StaffDeactivatedEvent of(UUID staffId, UUID adminId, UUID facilityId) {
        return new StaffDeactivatedEvent(UUID.randomUUID(), Instant.now(), staffId, adminId, facilityId);
    }
}
