package com.solorecord.solorecord_backend.events.model;

import java.time.Instant;
import java.util.UUID;

public record TestResultEnteredEvent(
        UUID eventId,
        Instant occurredAt,
        UUID resultId,
        UUID patientId,
        UUID labTechId,
        UUID facilityId,
        UUID testOrderId
) {

    public static TestResultEnteredEvent of(UUID resultId, UUID patientId, UUID labTechId, UUID facilityId, UUID testOrderId) {
        return new TestResultEnteredEvent(UUID.randomUUID(), Instant.now(), resultId, patientId, labTechId, facilityId, testOrderId);
    }
}
