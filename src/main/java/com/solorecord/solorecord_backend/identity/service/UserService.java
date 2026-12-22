package com.solorecord.solorecord_backend.identity.service;

import com.solorecord.solorecord_backend.facility.dto.request.StaffOnboardingRequest;
import com.solorecord.solorecord_backend.identity.dto.request.ActivateAccountRequest;
import com.solorecord.solorecord_backend.identity.dto.request.CreateUserRequest;
import com.solorecord.solorecord_backend.identity.dto.request.VerifyOtpRequest;
import com.solorecord.solorecord_backend.identity.dto.response.RegisterResponse;
import com.solorecord.solorecord_backend.identity.dto.response.CurrentUserResponse;
import com.solorecord.solorecord_backend.identity.dto.response.UserContactResponse;
import com.solorecord.solorecord_backend.identity.dto.response.UserResponse;

import java.util.List;
import java.util.UUID;

public interface UserService{

    RegisterResponse createUser(CreateUserRequest createUserRequest);

    void verifyOtp (VerifyOtpRequest request);

    void createSuperAdmin(String fullName, String email, String rawPassword, String phoneNumber);

    void deactivateStaff(UUID userId, UUID adminId, UUID facilityId);

    void reactivateStaff(UUID userId, UUID adminId, UUID facilityId);

    UserContactResponse getUserContact(UUID id);
    CurrentUserResponse getCurrentUser(UUID id);
    /** Full names for a set of users in one query. Unknown ids are left out of the map. */
    java.util.Map<UUID, String> getFullNames(java.util.Collection<UUID> ids);

    List<UserResponse> getUserByFacilityId(UUID facilityId);

    boolean existById (UUID id);

    void createFacilityAdmin(String fullName, String email, String phone, UUID facilityId);

    void requestActivationCode(String email);

    /** Sends a new sign-up code to a patient whose account is still waiting to be verified. */
    void resendSignupOtp(String email);

    void activateAccount(ActivateAccountRequest request);

    void createStaff(StaffOnboardingRequest request, UUID facilityAdminId, UUID facilityId);
}
