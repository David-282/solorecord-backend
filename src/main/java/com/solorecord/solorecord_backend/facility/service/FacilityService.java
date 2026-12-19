package com.solorecord.solorecord_backend.facility.service;

import com.solorecord.solorecord_backend.facility.dto.request.FacilityOnboardingRequest;
import com.solorecord.solorecord_backend.facility.dto.request.FacilityRejectRequest;
import com.solorecord.solorecord_backend.facility.dto.request.StaffOnboardingRequest;
import com.solorecord.solorecord_backend.facility.dto.response.AdminContactResponse;
import com.solorecord.solorecord_backend.facility.dto.response.FacilityAreaResponse;
import com.solorecord.solorecord_backend.facility.dto.response.FacilityOnboardingResponse;
import com.solorecord.solorecord_backend.facility.dto.response.PendingFacilityResponse;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

public interface FacilityService {

    FacilityOnboardingResponse onboardFacility (FacilityOnboardingRequest request);

    void  approveFacility (UUID facilityId, UUID reviewerId);


    @Transactional
    void disapproveFacility(UUID facilityId, UUID reviewerId, FacilityRejectRequest request);

    List<PendingFacilityResponse> getPendingFacilities();

    AdminContactResponse getAdminContact(UUID facilityId);

    String getFacilityName (UUID id);
    /** Facility names for a set of facilities in one query. Unknown ids are left out of the map. */
    java.util.Map<UUID, String> getFacilityNames(java.util.Collection<UUID> ids);

    /** The facility's LGA and state. Used by outbreak detection to place a case in an area. */
    FacilityAreaResponse getFacilityArea(UUID facilityId);

    /** IDs of approved facilities in an LGA. */
    List<UUID> getApprovedFacilityIdsInLga(UUID lgaId);

    /** IDs of approved facilities in a state. */
    List<UUID> getApprovedFacilityIdsInState(UUID stateId);
}
