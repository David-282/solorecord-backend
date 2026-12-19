package com.solorecord.solorecord_backend.facility.dto.response;

import java.time.LocalDateTime;
import java.util.UUID;

/** What the super admin needs to verify an application before approving it. */
public record PendingFacilityResponse(
        UUID id, String facilityName, String licenseNumber,
        String addressLine, UUID lgaId, String lgaName, String stateName,
        String adminFullName, String adminEmail, String adminPhone,
        LocalDateTime submittedAt
) {
}
