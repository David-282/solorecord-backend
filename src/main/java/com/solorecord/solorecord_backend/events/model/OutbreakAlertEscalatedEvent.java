package com.solorecord.solorecord_backend.events.model;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

public record OutbreakAlertEscalatedEvent(
        UUID eventId,
        Instant occurredAt,
        UUID alertId,
        UUID adminId,
        UUID facilityId
) {

    public static OutbreakAlertEscalatedEvent of(UUID alertId, UUID adminId, UUID facilityId) {
        return new OutbreakAlertEscalatedEvent(UUID.randomUUID(), Instant.now(), alertId, adminId, facilityId);
    }
}
