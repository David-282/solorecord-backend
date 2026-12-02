package com.solorecord.solorecord_backend.outbreak.dto.request;

import jakarta.validation.constraints.NotNull;

public record ReviewRequest(
        @NotNull Decision decision
) {

    public enum Decision {
        CONFIRM_DISMISSAL,
        REOPEN
    }
}
