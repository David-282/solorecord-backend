package com.solorecord.solorecord_backend.outbreak.service;

import com.solorecord.solorecord_backend.events.model.OutbreakAlertDismissedEvent;
import com.solorecord.solorecord_backend.events.model.OutbreakAlertEscalatedEvent;
import com.solorecord.solorecord_backend.events.model.OutbreakAlertReviewedEvent;
import com.solorecord.solorecord_backend.events.publisher.EventPublisher;
import com.solorecord.solorecord_backend.facility.dto.response.FacilityAreaResponse;
import com.solorecord.solorecord_backend.facility.service.FacilityService;
import com.solorecord.solorecord_backend.outbreak.data.model.AlertStatus;
import com.solorecord.solorecord_backend.outbreak.data.model.GeographyScope;
import com.solorecord.solorecord_backend.outbreak.data.model.OutbreakAlert;
import com.solorecord.solorecord_backend.outbreak.data.repository.OutbreakAlertRepository;
import com.solorecord.solorecord_backend.outbreak.dto.request.ReviewRequest;
import com.solorecord.solorecord_backend.outbreak.dto.response.AlertResponse;
import com.solorecord.solorecord_backend.outbreak.exception.AlertNotFoundException;
import com.solorecord.solorecord_backend.outbreak.exception.InvalidAlertStateException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * A facility admin sees and acts on alerts for the LGA and state their facility is in; any admin in
 * that area can act. An alert outside their area is "not found". Dismissals go to the super admin.
 */
@Service
@RequiredArgsConstructor
public class OutbreakAlertService {

    private final OutbreakAlertRepository alertRepository;
    private final FacilityService facilityService;
    private final EventPublisher eventPublisher;

    @Transactional(readOnly = true)
    public List<AlertResponse> listForFacility(UUID facilityId, AlertStatus status) {
        FacilityAreaResponse area = facilityService.getFacilityArea(facilityId);
        List<OutbreakAlert> alerts = new ArrayList<>();
        alerts.addAll(alertRepository.findByGeographyScopeAndGeographyId(GeographyScope.LGA, area.lgaId()));
        alerts.addAll(alertRepository.findByGeographyScopeAndGeographyId(GeographyScope.STATE, area.stateId()));
        return alerts.stream()
                .filter(a -> status == null || a.getStatus() == status)
                .sorted(Comparator.comparing(OutbreakAlert::getDetectedAt).reversed())
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<AlertResponse> listAll(AlertStatus status) {
        return alertRepository.findAllByOrderByDetectedAtDesc().stream()
                .filter(a -> status == null || a.getStatus() == status)
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public AlertResponse getForFacility(UUID alertId, UUID facilityId) {
        return toResponse(loadForFacility(alertId, facilityId));
    }

    @Transactional(readOnly = true)
    public AlertResponse getAny(UUID alertId) {
        return toResponse(load(alertId));
    }

    @Transactional
    public AlertResponse escalate(UUID alertId, UUID adminId, UUID facilityId) {
        OutbreakAlert alert = loadForFacility(alertId, facilityId);
        if (!alert.isActionable()) {
            throw new InvalidAlertStateException("Only an open or reopened alert can be escalated");
        }
        alert.escalate(adminId);
        eventPublisher.publish(OutbreakAlertEscalatedEvent.of(alert.getId(), adminId, facilityId));
        return toResponse(alert);
    }

    @Transactional
    public AlertResponse dismiss(UUID alertId, UUID adminId, UUID facilityId, String reason) {
        OutbreakAlert alert = loadForFacility(alertId, facilityId);
        if (!alert.isActionable()) {
            throw new InvalidAlertStateException("Only an open or reopened alert can be dismissed");
        }
        alert.dismiss(reason.strip());
        eventPublisher.publish(OutbreakAlertDismissedEvent.of(alert.getId(), adminId, facilityId));
        return toResponse(alert);
    }

    @Transactional
    public AlertResponse review(UUID alertId, UUID superAdminId, ReviewRequest.Decision decision) {
        OutbreakAlert alert = load(alertId);
        if (!alert.awaitsReview()) {
            throw new InvalidAlertStateException("Only a dismissed alert that has not been reviewed can be reviewed");
        }
        if (decision == ReviewRequest.Decision.REOPEN) {
            alert.reopen(superAdminId);
        } else {
            alert.confirmDismissal(superAdminId);
        }
        eventPublisher.publish(OutbreakAlertReviewedEvent.of(alert.getId(), superAdminId, decision.name()));
        return toResponse(alert);
    }

    private OutbreakAlert load(UUID alertId) {
        return alertRepository.findById(alertId)
                .orElseThrow(() -> new AlertNotFoundException("Alert not found"));
    }

    private OutbreakAlert loadForFacility(UUID alertId, UUID facilityId) {
        OutbreakAlert alert = load(alertId);
        FacilityAreaResponse area = facilityService.getFacilityArea(facilityId);
        UUID areaId = alert.getGeographyScope() == GeographyScope.LGA ? area.lgaId() : area.stateId();
        if (!areaId.equals(alert.getGeographyId())) {
            throw new AlertNotFoundException("Alert not found");
        }
        return alert;
    }

    private AlertResponse toResponse(OutbreakAlert a) {
        return new AlertResponse(a.getId(), a.getCondition(), a.getCaseCount(), a.getGeography(),
                a.getGeographyScope(), a.getWindowStart(), a.getWindowEnd(), a.getStatus(), a.getDetectedAt(),
                a.getEscalatedBy(), a.getEscalatedAt(), a.getDismissalReason(),
                a.getReviewedBySuperAdmin(), a.getReviewDecision());
    }
}
