package com.solorecord.solorecord_backend.events.model;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

public record OutbreakAlertReviewedEvent(
        UUID eventId,
        Instant occurredAt,
        UUID alertId,
        UUID superAdminId,
        String decision
) {

    public static OutbreakAlertReviewedEvent of(UUID alertId, UUID superAdminId, String decision) {
        return new OutbreakAlertReviewedEvent(UUID.randomUUID(), Instant.now(), alertId, superAdminId, decision);
    }
}
