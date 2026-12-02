package com.solorecord.solorecord_backend.audit;

import com.solorecord.solorecord_backend.audit.data.model.AuditLog;
import com.solorecord.solorecord_backend.audit.data.repository.AuditLogRepository;
import com.solorecord.solorecord_backend.audit.dto.response.AuditLogResponse;
import com.solorecord.solorecord_backend.audit.dto.response.PageResponse;
import com.solorecord.solorecord_backend.audit.service.AuditLogServiceImpl;
import com.solorecord.solorecord_backend.facility.service.FacilityService;
import com.solorecord.solorecord_backend.identity.dto.response.UserContactResponse;
import com.solorecord.solorecord_backend.identity.exception.UserNotFoundException;
import com.solorecord.solorecord_backend.identity.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditLogServiceImplTest {

    private final UUID actorId = UUID.randomUUID();
    private final UUID patientId = UUID.randomUUID();
    private final UUID facilityId = UUID.randomUUID();

    private AuditLogRepository repository;
    private UserService userService;
    private FacilityService facilityService;
    private AuditLogServiceImpl service;

    @BeforeEach
    void setUp() {
        repository = mock(AuditLogRepository.class);
        userService = mock(UserService.class);
        facilityService = mock(FacilityService.class);
        service = new AuditLogServiceImpl(repository, userService, facilityService);
    }

    @Test
    void logSavesAnEntryWithAllFieldsAndATimestamp() {
        UUID entityId = UUID.randomUUID();

        service.log(actorId, "DIAGNOSIS_RECORDED", "Diagnosis", entityId, patientId, facilityId, null);

        ArgumentCaptor<AuditLog> saved = ArgumentCaptor.forClass(AuditLog.class);
        verify(repository).save(saved.capture());
        assertEquals(actorId, saved.getValue().getActorUserId());
        assertEquals("DIAGNOSIS_RECORDED", saved.getValue().getAction());
        assertEquals(entityId, saved.getValue().getEntityId());
        assertEquals(patientId, saved.getValue().getPatientId());
        assertEquals(facilityId, saved.getValue().getFacilityId());
        assertEquals(false, saved.getValue().getTimestamp() == null);
    }

    @Test
    void patientTrailResolvesNames() {
        AuditLog entry = new AuditLog(actorId, "RECORD_VIEWED", "CLINICAL_RECORD", patientId, patientId, facilityId, null);
        Page<AuditLog> page = new PageImpl<>(List.of(entry));
        when(repository.findByPatientId(any(UUID.class), any(Pageable.class))).thenReturn(page);
        when(userService.getUserContact(actorId)).thenReturn(new UserContactResponse("Dr Who", "dr@x.com"));
        when(facilityService.getFacilityName(facilityId)).thenReturn("General Hospital");

        PageResponse<AuditLogResponse> result = service.forPatient(patientId, 0, 20);

        assertEquals("Dr Who", result.content().get(0).actorName());
        assertEquals("General Hospital", result.content().get(0).facilityName());
    }

    @Test
    void unknownUserOrFacilityLeavesNameNullInsteadOfFailing() {
        AuditLog entry = new AuditLog(actorId, "RECORD_VIEWED", "CLINICAL_RECORD", patientId, patientId, facilityId, null);
        when(repository.findByFacilityId(any(UUID.class), any(Pageable.class))).thenReturn(new PageImpl<>(List.of(entry)));
        when(userService.getUserContact(actorId)).thenThrow(new UserNotFoundException("gone"));
        when(facilityService.getFacilityName(facilityId)).thenThrow(new RuntimeException("missing"));

        PageResponse<AuditLogResponse> result = service.forFacility(facilityId, 0, 20);

        assertNull(result.content().get(0).actorName());
        assertNull(result.content().get(0).facilityName());
    }

    @Test
    void pageSizeIsCapped() {
        when(repository.findByPatientId(any(UUID.class), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

        service.forPatient(patientId, -5, 100000);

        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(repository).findByPatientId(any(UUID.class), pageable.capture());
        assertEquals(100, pageable.getValue().getPageSize());
        assertEquals(0, pageable.getValue().getPageNumber());
    }
}
