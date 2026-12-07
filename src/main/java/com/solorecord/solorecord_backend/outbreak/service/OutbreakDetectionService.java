package com.solorecord.solorecord_backend.outbreak.service;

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
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Rule-based detection. A case is a completed positive lab result. When a positive result completes,
 * count the positive results of that test type in the rule's time window across the facilities in the
 * same LGA or state; if the count reaches the rule's minimum, raise one alert for that condition and
 * area, or refresh the one already running. Only counts are used, never patients.
 */
@Service
@RequiredArgsConstructor
public class OutbreakDetectionService {

    private static final Logger log = LoggerFactory.getLogger(OutbreakDetectionService.class);

    private final OutbreakThresholdRuleRepository ruleRepository;
    private final OutbreakAlertRepository alertRepository;
    private final LabService labService;
    private final FacilityService facilityService;
    private final EventPublisher eventPublisher;

    @Transactional
    public void evaluate(TestResultCompletedEvent event) {
        if (!event.positive()) {
            return;
        }

        TestType testType = parse(event.testType());
        if (testType == null || testType == TestType.OTHER) {
            return;
        }

        Optional<OutbreakThresholdRule> found = ruleRepository.findByCondition(testType);
        if (found.isEmpty()) {
            return;
        }
        OutbreakThresholdRule rule = found.get();

        FacilityAreaResponse area = facilityService.getFacilityArea(event.facilityId());
        boolean byLga = rule.getGeographyScope() == GeographyScope.LGA;
        UUID geographyId = byLga ? area.lgaId() : area.stateId();
        String geography = byLga ? area.lgaName() + " LGA, " + area.stateName() : area.stateName() + " State";
        List<UUID> facilityIds = byLga
                ? facilityService.getApprovedFacilityIdsInLga(area.lgaId())
                : facilityService.getApprovedFacilityIdsInState(area.stateId());

        LocalDateTime windowEnd = LocalDateTime.now();
        LocalDateTime windowStart = windowEnd.minusDays(rule.getTimeWindowDays());
        long caseCount = labService.countPositiveCompletedResults(testType, facilityIds, windowStart);

        if (caseCount < rule.getMinCaseCount()) {
            return;
        }

        Optional<OutbreakAlert> running = alertRepository
                .findFirstByConditionAndGeographyScopeAndGeographyIdAndStatusIn(
                        testType, rule.getGeographyScope(), geographyId, AlertStatus.ACTIVE);

        if (running.isPresent()) {
            running.get().refresh((int) caseCount, windowStart, windowEnd);
            return;
        }

        OutbreakAlert alert = alertRepository.save(new OutbreakAlert(
                testType, (int) caseCount, geography, rule.getGeographyScope(), geographyId, windowStart, windowEnd));
        log.info("Outbreak alert raised: {} in {} ({} cases)", testType, geography, caseCount);

        eventPublisher.publish(OutbreakAlertRaisedEvent.of(
                alert.getId(), testType.name(), alert.getCaseCount(), geography,
                rule.getGeographyScope().name(), geographyId, windowStart, windowEnd));
    }

    private TestType parse(String name) {
        try {
            return TestType.valueOf(name);
        } catch (IllegalArgumentException | NullPointerException ex) {
            return null;
        }
    }
}
