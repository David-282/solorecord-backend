package com.solorecord.solorecord_backend.events.model;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

public record OutbreakAlertRaisedEvent(
        UUID eventId,
        Instant occurredAt,
        UUID alertId,
        String condition,
        int caseCount,
        String geography,
        String geographyScope,
        UUID geographyId,
        LocalDateTime windowStart,
        LocalDateTime windowEnd
) {

    public static OutbreakAlertRaisedEvent of(UUID alertId, String condition, int caseCount, String geography, String geographyScope, UUID geographyId, LocalDateTime windowStart, LocalDateTime windowEnd) {
        return new OutbreakAlertRaisedEvent(UUID.randomUUID(), Instant.now(), alertId, condition, caseCount, geography, geographyScope, geographyId, windowStart, windowEnd);
    }
}
