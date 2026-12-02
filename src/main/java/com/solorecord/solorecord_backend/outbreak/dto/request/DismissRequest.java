package com.solorecord.solorecord_backend.outbreak.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DismissRequest(
        @NotBlank @Size(max = 500) String reason
) {
}
