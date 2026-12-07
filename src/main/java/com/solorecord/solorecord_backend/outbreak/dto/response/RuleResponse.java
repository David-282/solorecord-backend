package com.solorecord.solorecord_backend.outbreak.dto.response;

import com.solorecord.solorecord_backend.lab.data.model.TestType;
import com.solorecord.solorecord_backend.outbreak.data.model.GeographyScope;

public record RuleResponse(
        TestType condition,
        int minCaseCount,
        int timeWindowDays,
        GeographyScope geographyScope
) {
}
