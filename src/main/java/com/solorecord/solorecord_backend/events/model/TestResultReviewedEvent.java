package com.solorecord.solorecord_backend.events.model;

import java.time.Instant;
import java.util.UUID;

/** Raised when the reviewing doctor marks a completed lab result as reviewed. */
public record TestResultReviewedEvent(
        UUID eventId,
        Instant occurredAt,
        UUID resultId,
        UUID patientId,
        UUID doctorId,
        UUID facilityId
) {

    public static TestResultReviewedEvent of(UUID resultId, UUID patientId, UUID doctorId, UUID facilityId) {
        return new TestResultReviewedEvent(UUID.randomUUID(), Instant.now(), resultId, patientId, doctorId, facilityId);
    }
}
