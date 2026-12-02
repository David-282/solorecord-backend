package com.solorecord.solorecord_backend.outbreak;

import com.solorecord.solorecord_backend.events.model.OutbreakAlertRaisedEvent;
import com.solorecord.solorecord_backend.events.model.TestResultCompletedEvent;
import com.solorecord.solorecord_backend.events.publisher.EventPublisher;
import com.solorecord.solorecord_backend.facility.dto.response.FacilityAreaResponse;
import com.solorecord.solorecord_backend.facility.service.FacilityService;
import com.solorecord.solorecord_backend.lab.data.model.TestType;
import com.solorecord.solorecord_backend.lab.service.LabService;
import com.solorecord.solorecord_backend.outbreak.data.model.AlertStatus;
import com.solorecord.solorecord_backend.outbreak.data.model.GeographyScope;
import com.solorecord.solorecord_backend.outbreak.data.model.OutbreakAlert;
import com.solorecord.solorecord_backend.outbreak.data.model.OutbreakThresholdRule;
import com.solorecord.solorecord_backend.outbreak.data.repository.OutbreakAlertRepository;
import com.solorecord.solorecord_backend.outbreak.data.repository.OutbreakThresholdRuleRepository;
import com.solorecord.solorecord_backend.outbreak.service.OutbreakDetectionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OutbreakDetectionServiceTest {

    @Mock OutbreakThresholdRuleRepository ruleRepository;
    @Mock OutbreakAlertRepository alertRepository;
    @Mock LabService labService;
    @Mock FacilityService facilityService;
    @Mock EventPublisher eventPublisher;
    @InjectMocks OutbreakDetectionService service;

    private final UUID facilityId = UUID.randomUUID();
    private final UUID lgaId = UUID.randomUUID();
    private final UUID stateId = UUID.randomUUID();

    private TestResultCompletedEvent event(String type, boolean positive) {
        return TestResultCompletedEvent.of(UUID.randomUUID(), UUID.randomUUID(), facilityId, type,
                UUID.randomUUID(), UUID.randomUUID(), positive);
    }

    @BeforeEach
    void area() {
        lenient().when(facilityService.getFacilityArea(facilityId))
                .thenReturn(new FacilityAreaResponse(lgaId, "Ikeja", stateId, "Lagos"));
        lenient().when(facilityService.getApprovedFacilityIdsInLga(lgaId)).thenReturn(List.of(facilityId));
        lenient().when(facilityService.getApprovedFacilityIdsInState(stateId)).thenReturn(List.of(facilityId));
    }

    private void rule(TestType type, int min, GeographyScope scope) {
        when(ruleRepository.findByCondition(type))
                .thenReturn(Optional.of(new OutbreakThresholdRule(type, min, 7, scope)));
    }

    @Test
    void negativeResultIsIgnored() {
        service.evaluate(event("CHOLERA", false));
        verifyNoInteractions(ruleRepository, labService, eventPublisher);
    }

    @Test
    void otherIsNeverCounted() {
        service.evaluate(event("OTHER", true));
        verifyNoInteractions(ruleRepository, labService, eventPublisher);
    }

    @Test
    void noRuleMeansNoAlert() {
        when(ruleRepository.findByCondition(TestType.MALARIA)).thenReturn(Optional.empty());
        service.evaluate(event("MALARIA", true));
        verify(alertRepository, never()).save(any());
    }

    @Test
    void belowThresholdRaisesNothing() {
        rule(TestType.MENINGITIS, 5, GeographyScope.LGA);
        when(labService.countPositiveCompletedResults(eq(TestType.MENINGITIS), any(), any(LocalDateTime.class))).thenReturn(4L);
        service.evaluate(event("MENINGITIS", true));
        verify(alertRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void reachingThresholdRaisesOneAlertAndPublishes() {
        rule(TestType.LASSA_FEVER, 1, GeographyScope.LGA);
        when(labService.countPositiveCompletedResults(eq(TestType.LASSA_FEVER), any(), any(LocalDateTime.class))).thenReturn(1L);
        when(alertRepository.findFirstByConditionAndGeographyScopeAndGeographyIdAndStatusIn(any(), any(), any(), any()))
                .thenReturn(Optional.empty());
        when(alertRepository.save(any(OutbreakAlert.class))).thenAnswer(i -> i.getArgument(0));

        service.evaluate(event("LASSA_FEVER", true));

        verify(alertRepository).save(any(OutbreakAlert.class));
        verify(eventPublisher).publish(any(OutbreakAlertRaisedEvent.class));
    }

    @Test
    void runningAlertIsUpdatedNotDuplicated() {
        rule(TestType.CHOLERA, 1, GeographyScope.STATE);
        when(labService.countPositiveCompletedResults(eq(TestType.CHOLERA), any(), any(LocalDateTime.class))).thenReturn(3L);
        OutbreakAlert running = new OutbreakAlert(TestType.CHOLERA, 1, "Lagos State", GeographyScope.STATE,
                stateId, LocalDateTime.now().minusDays(7), LocalDateTime.now());
        when(alertRepository.findFirstByConditionAndGeographyScopeAndGeographyIdAndStatusIn(
                eq(TestType.CHOLERA), eq(GeographyScope.STATE), eq(stateId), eq(AlertStatus.ACTIVE)))
                .thenReturn(Optional.of(running));

        service.evaluate(event("CHOLERA", true));

        org.junit.jupiter.api.Assertions.assertEquals(3, running.getCaseCount());
        verify(alertRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }
}
