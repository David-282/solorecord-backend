package com.solorecord.solorecord_backend.identity.dto.response;

import com.solorecord.solorecord_backend.identity.data.model.AccountStatus;

import java.util.UUID;

/** The signed-in user's own details, so a page can show their name and facility after a refresh. */
public record CurrentUserResponse(
        UUID id, String fullName, String email, String role, AccountStatus status,
        UUID facilityId, String facilityName
) {
}
