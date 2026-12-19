package com.solorecord.solorecord_backend.patient.service;

import com.solorecord.solorecord_backend.events.model.AccessApprovedEvent;
import com.solorecord.solorecord_backend.events.model.AccessDeniedEvent;
import com.solorecord.solorecord_backend.events.model.AccessRequestedEvent;
import com.solorecord.solorecord_backend.events.model.AccessRevokedEvent;
import com.solorecord.solorecord_backend.events.publisher.EventPublisher;
import com.solorecord.solorecord_backend.facility.service.FacilityService;
import com.solorecord.solorecord_backend.identity.service.UserService;
import com.solorecord.solorecord_backend.patient.Mapper;
import com.solorecord.solorecord_backend.patient.data.model.AccessGrant;
import com.solorecord.solorecord_backend.patient.data.model.AccessStatus;
import com.solorecord.solorecord_backend.patient.data.repository.AccessGrantRepository;
import com.solorecord.solorecord_backend.patient.data.repository.PatientRepository;
import com.solorecord.solorecord_backend.patient.dto.request.AccessRequest;
import com.solorecord.solorecord_backend.patient.dto.response.AccessGrantResponse;
import com.solorecord.solorecord_backend.patient.exception.*;
import com.solorecord.solorecord_backend.patient.utility.NameMasker;
import lombok.AllArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;


import static com.solorecord.solorecord_backend.patient.Mapper.map;

@Service
@AllArgsConstructor
@Transactional
public class AccessGrantImpl implements AccessGrantService{

    private final PatientRepository patientRepository;
    private final AccessGrantRepository accessGrantRepository;
    private final EventPublisher eventPublisher;
    private final UserService userService;
    private final FacilityService facilityService;


    @Override
    public AccessGrantResponse accessRequest(UUID doctorId, UUID doctorFacilityId, AccessRequest request) {
        if (doctorFacilityId == null) {
            throw new InvalidAccessRequestException("Doctor is not attached to a facility");
        }

        if (!patientRepository.existsById(request.getPatientId())) {
            throw new UserNotFoundException("User not found");
        }

        boolean alreadyOpen = accessGrantRepository
                .existsByDoctorIdAndPatientIdAndFacilityIdAndStatusIn(
                        doctorId,
                        request.getPatientId(),
                        doctorFacilityId,
                        List.of(AccessStatus.PENDING, AccessStatus.GRANTED));

        if (alreadyOpen) {
            throw new DuplicateAccessRequestException(
                    "An active or pending access request already exists");
        }

        AccessGrant grant =  accessGrantRepository.save(
                new AccessGrant(request.getPatientId(), doctorId, doctorFacilityId));

        eventPublisher.publish(AccessRequestedEvent.of(grant.getId(),grant.getPatientId(),grant.getDoctorId(),grant.getFacilityId()));


        return toResponses(List.of(grant), true).get(0);
    }

    @Override
    public void accessApprove(UUID callerPatientId, UUID grantId) {
        AccessGrant access = loadOwnedGrant(callerPatientId, grantId);
        requireStatus(access, AccessStatus.PENDING, "Only pending requests can be approved");
        access.grant();
        accessGrantRepository.save(access);
        eventPublisher.publish(AccessApprovedEvent.of(access.getId(), access.getPatientId(), access.getDoctorId(), access.getFacilityId()));
    }

    @Override
    public void accessDeny(UUID callerPatientId, UUID grantId) {
        AccessGrant access = loadOwnedGrant(callerPatientId, grantId);
        requireStatus(access, AccessStatus.PENDING, "Only pending requests can be denied");
        access.deny();
        accessGrantRepository.save(access);
        eventPublisher.publish(AccessDeniedEvent.of(access.getId(), access.getPatientId(), access.getDoctorId(), access.getFacilityId()));
    }

    @Override
    public void accessRevoke(UUID callerPatientId, UUID grantId) {
        AccessGrant access = loadOwnedGrant(callerPatientId, grantId);
        requireStatus(access, AccessStatus.GRANTED, "Only granted access can be revoked");
        access.revoke();
        accessGrantRepository.save(access);
        eventPublisher.publish(AccessRevokedEvent.of(access.getId(), access.getPatientId(), access.getDoctorId(), access.getFacilityId()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<AccessGrantResponse> listPending(UUID callerPatientId) {
        return toResponses(accessGrantRepository
                .findByPatientIdAndStatusOrderByCreatedAtDesc(callerPatientId, AccessStatus.PENDING), false);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AccessGrantResponse> listForDoctor(UUID doctorId) {
        return toResponses(accessGrantRepository.findByDoctorIdOrderByCreatedAtDesc(doctorId), true);
    }

    @Override
    @Transactional(readOnly = true)
    public List<AccessGrantResponse> listForPatient(UUID patientId) {
        return toResponses(accessGrantRepository.findByPatientIdOrderByCreatedAtDesc(patientId), false);
    }

    /**
     * Adds names with one lookup for the whole list. A doctor only sees the patient's full name
     * while the grant is active; before approval and after a denial or revocation it stays masked,
     * the same as in the patient lookup.
     */
    private List<AccessGrantResponse> toResponses(List<AccessGrant> grants, boolean viewerIsDoctor) {
        Set<UUID> userIds = new HashSet<>();
        Set<UUID> facilityIds = new HashSet<>();
        grants.forEach(g -> {
            userIds.add(g.getPatientId());
            userIds.add(g.getDoctorId());
            facilityIds.add(g.getFacilityId());
        });
        Map<UUID, String> users = userService.getFullNames(userIds);
        Map<UUID, String> facilities = facilityService.getFacilityNames(facilityIds);

        return grants.stream().map(g -> {
            AccessGrantResponse response = map(g);
            String patientName = users.get(g.getPatientId());
            if (viewerIsDoctor && g.getStatus() != AccessStatus.GRANTED && patientName != null) {
                patientName = NameMasker.mask(patientName);
            }
            response.setPatientName(patientName);
            response.setDoctorName(users.get(g.getDoctorId()));
            response.setFacilityName(facilities.get(g.getFacilityId()));
            return response;
        }).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public boolean hasActiveAccess(UUID doctorId, UUID facilityId, UUID patientId) {
        if (doctorId == null || facilityId == null || patientId == null) {
            return false;
        }
        return accessGrantRepository.existsByDoctorIdAndPatientIdAndFacilityIdAndStatusIn(
                doctorId, patientId, facilityId, List.of(AccessStatus.GRANTED));
    }

    private AccessGrant loadOwnedGrant(UUID callerPatientId, UUID grantId) {
        return accessGrantRepository.findById(grantId)
                .filter(g -> g.getPatientId().equals(callerPatientId))
                .orElseThrow(() -> new AccessGrantNotFoundException("Access request not found"));
    }

    private void requireStatus(AccessGrant access, AccessStatus expected, String message) {
        if (access.getStatus() != expected) {
            throw new InvalidAccessStateException(message);
        }
    }
}
