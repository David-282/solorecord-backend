package com.solorecord.solorecord_backend.outbreak.dto.response;

import com.solorecord.solorecord_backend.lab.data.model.TestType;
import com.solorecord.solorecord_backend.outbreak.data.model.AlertStatus;
import com.solorecord.solorecord_backend.outbreak.data.model.GeographyScope;

import java.time.LocalDateTime;
import java.util.UUID;

public record AlertResponse(
        UUID id,
        TestType condition,
        int caseCount,
        String geography,
        GeographyScope geographyScope,
        LocalDateTime windowStart,
        LocalDateTime windowEnd,
        AlertStatus status,
        LocalDateTime detectedAt,
        UUID escalatedBy,
        LocalDateTime escalatedAt,
        String dismissalReason,
        UUID reviewedBySuperAdmin,
        String reviewDecision
) {
}
