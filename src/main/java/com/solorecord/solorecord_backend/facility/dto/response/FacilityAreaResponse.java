package com.solorecord.solorecord_backend.facility.dto.response;

import java.util.UUID;

/** Where a facility is: its LGA and the state that LGA belongs to. */
public record FacilityAreaResponse(
        UUID lgaId,
        String lgaName,
        UUID stateId,
        String stateName
) {
}
