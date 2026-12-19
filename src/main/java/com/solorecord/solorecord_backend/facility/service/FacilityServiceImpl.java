package com.solorecord.solorecord_backend.facility.service;

import com.solorecord.solorecord_backend.events.model.FacilityApprovedEvent;
import com.solorecord.solorecord_backend.events.model.FacilityRejectedEvent;
import com.solorecord.solorecord_backend.events.publisher.EventPublisher;
import com.solorecord.solorecord_backend.facility.data.model.Facility;
import com.solorecord.solorecord_backend.facility.data.model.FacilityStatus;
import com.solorecord.solorecord_backend.facility.data.repository.FacilityRepository;
import com.solorecord.solorecord_backend.facility.dto.request.FacilityOnboardingRequest;
import com.solorecord.solorecord_backend.facility.dto.request.FacilityRejectRequest;
import com.solorecord.solorecord_backend.facility.dto.response.AdminContactResponse;
import com.solorecord.solorecord_backend.facility.dto.response.FacilityOnboardingResponse;
import com.solorecord.solorecord_backend.facility.dto.response.PendingFacilityResponse;
import com.solorecord.solorecord_backend.facility.exception.*;
import com.solorecord.solorecord_backend.facility.location.models.Lga;
import com.solorecord.solorecord_backend.facility.location.models.State;
import com.solorecord.solorecord_backend.facility.location.repository.LgaRepository;
import com.solorecord.solorecord_backend.facility.location.repository.StateRepository;
import com.solorecord.solorecord_backend.facility.dto.response.FacilityAreaResponse;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.solorecord.solorecord_backend.facility.Mapper.*;

@Service
@RequiredArgsConstructor
public class FacilityServiceImpl implements FacilityService{

    private final FacilityRepository facilityRepo;
    private final LgaRepository lgaRepo;
    private final StateRepository stateRepo;
    private final EventPublisher eventPublisher;


    @Override
    @Transactional
    public FacilityOnboardingResponse onboardFacility(FacilityOnboardingRequest request) {

        String licenseNumber = request.getLicenseNumber().toLowerCase().strip();

        if(!lgaRepo.existsById(request.getLgaId())){
            throw new LGADoesNotExistException("Pls input a valid LGA");
        }

         if (facilityRepo.existsByLicenseNumberAndStatus(licenseNumber, FacilityStatus.PENDING) ){
          throw new FacilityInReviewException("The facility is under review, we would send a mail as soon as possible");
         }

        if (facilityRepo.existsByLicenseNumberAndStatus(licenseNumber, FacilityStatus.APPROVED)) {
            throw new FacilityAlreadyApprovedException("The facility already exist, thanks for using our facility ");
        }

        Facility facility =  facilityRepo.save(map(request, licenseNumber));
        String message = "Facility has been successfully submitted for review, we would get back to u soonest by email. Thank u";


        return map(facility, message);
    }

    @Override
    @Transactional
    public void  approveFacility(UUID facilityId, UUID reviewerId){

        Facility facility =  facilityRepo.findById(facilityId).orElseThrow(() ->  new FacilityDoesNotExsitEception("The said facility is not valid "));

        facility.approve(reviewerId);
        facilityRepo.save(facility);
        eventPublisher.publish(FacilityApprovedEvent.of(
                facilityId,
                reviewerId
        ));
    }

    @Transactional
    @Override
    public void disapproveFacility(UUID facilityId, UUID reviewerId, FacilityRejectRequest request){

        Facility facility =  facilityRepo.findById(facilityId).orElseThrow(() ->  new FacilityDoesNotExsitEception("The said facility is not valid "));

        facility.reject(reviewerId, request.rejectionMessage());
        facilityRepo.save(facility);

        eventPublisher.publish(FacilityRejectedEvent.of(
                facility.getId(), facility.getFacilityName(), facility.getAdminFullName(),
                facility.getAdminEmail(), request.rejectionMessage(), reviewerId));
    }


    @Override
    @Transactional(readOnly = true)
    public AdminContactResponse getAdminContact(UUID facilityId) {
        Facility facility = facilityRepo.findById(facilityId)
                .orElseThrow(() -> new FacilityDoesNotExsitEception("The said facility is not valid"));

        if (facility.getStatus() != FacilityStatus.APPROVED) {
            throw new FacilityNotApprovedException("Admin contact is only available for approved facilities");
        }

        return new AdminContactResponse(
                facility.getAdminFullName(),
                facility.getAdminEmail(),
                facility.getAdminPhone());
    }

    @Override
    @Transactional(readOnly = true)
    public FacilityAreaResponse getFacilityArea(UUID facilityId) {
        Facility facility = facilityRepo.findById(facilityId)
                .orElseThrow(() -> new FacilityDoesNotExsitEception("The said facility is not valid"));
        var lga = lgaRepo.findById(facility.getLgaId())
                .orElseThrow(() -> new FacilityDoesNotExsitEception("The facility's LGA is not valid"));
        var state = stateRepo.findById(lga.getStateId())
                .orElseThrow(() -> new FacilityDoesNotExsitEception("The facility's state is not valid"));
        return new FacilityAreaResponse(lga.getId(), lga.getName(), state.getId(), state.getName());
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> getApprovedFacilityIdsInLga(UUID lgaId) {
        return facilityRepo.findIdsByStatusAndLgaId(FacilityStatus.APPROVED, lgaId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<UUID> getApprovedFacilityIdsInState(UUID stateId) {
        return facilityRepo.findIdsByStatusAndStateId(FacilityStatus.APPROVED, stateId);
    }

    @Override
    public String getFacilityName(UUID id) {
        Facility facility = facilityRepo.findById(id).get();
        return facility.getFacilityName();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<UUID, String> getFacilityNames(java.util.Collection<UUID> ids) {
        Map<UUID, String> names = new HashMap<>();
        if (ids == null || ids.isEmpty()) {
            return names;
        }
        facilityRepo.findAllById(ids.stream().filter(java.util.Objects::nonNull).distinct().toList())
                .forEach(facility -> names.put(facility.getId(), facility.getFacilityName()));
        return names;
    }

    @Override
    @Transactional(readOnly = true)
    public List<PendingFacilityResponse> getPendingFacilities() {
        Map<UUID, Lga> lgas = new HashMap<>();
        Map<UUID, State> states = new HashMap<>();
        return facilityRepo.findByStatusOrderBySubmittedAtAsc(FacilityStatus.PENDING).stream()
                .map(facility -> {
                    Lga lga = lgas.computeIfAbsent(facility.getLgaId(),
                            id -> lgaRepo.findById(id).orElse(null));
                    State state = lga == null ? null : states.computeIfAbsent(lga.getStateId(),
                            id -> stateRepo.findById(id).orElse(null));
                    return new PendingFacilityResponse(
                            facility.getId(), facility.getFacilityName(), facility.getLicenseNumber(),
                            facility.getAddressLine(), facility.getLgaId(),
                            lga == null ? null : lga.getName(), state == null ? null : state.getName(),
                            facility.getAdminFullName(), facility.getAdminEmail(), facility.getAdminPhone(),
                            facility.getSubmittedAt());
                })
                .toList();
    }
}
