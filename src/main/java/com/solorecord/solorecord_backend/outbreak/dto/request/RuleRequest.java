package com.solorecord.solorecord_backend.outbreak.dto.request;

import com.solorecord.solorecord_backend.outbreak.data.model.GeographyScope;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record RuleRequest(
        @NotNull @Min(1) @Max(10000) Integer minCaseCount,
        @NotNull @Min(1) @Max(90) Integer timeWindowDays,
        @NotNull GeographyScope geographyScope
) {
}
