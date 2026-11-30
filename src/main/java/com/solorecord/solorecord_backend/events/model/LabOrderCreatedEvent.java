package com.solorecord.solorecord_backend.events.model;

import java.time.Instant;
import java.util.UUID;

public record LabOrderCreatedEvent(
        UUID eventId,
        Instant occurredAt,
        UUID orderId,
        UUID patientId,
        UUID doctorId,
        UUID facilityId
) {

    public static LabOrderCreatedEvent of(UUID orderId, UUID patientId, UUID doctorId, UUID facilityId) {
        return new LabOrderCreatedEvent(UUID.randomUUID(), Instant.now(), orderId, patientId, doctorId, facilityId);
    }
}
