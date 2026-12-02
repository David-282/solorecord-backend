package com.solorecord.solorecord_backend.outbreak;

import com.solorecord.solorecord_backend.events.model.OutbreakAlertDismissedEvent;
import com.solorecord.solorecord_backend.events.model.OutbreakAlertEscalatedEvent;
import com.solorecord.solorecord_backend.events.model.OutbreakAlertReviewedEvent;
import com.solorecord.solorecord_backend.events.publisher.EventPublisher;
import com.solorecord.solorecord_backend.facility.dto.response.FacilityAreaResponse;
import com.solorecord.solorecord_backend.facility.service.FacilityService;
import com.solorecord.solorecord_backend.lab.data.model.TestType;
import com.solorecord.solorecord_backend.outbreak.data.model.AlertStatus;
import com.solorecord.solorecord_backend.outbreak.data.model.GeographyScope;
import com.solorecord.solorecord_backend.outbreak.data.model.OutbreakAlert;
import com.solorecord.solorecord_backend.outbreak.data.repository.OutbreakAlertRepository;
import com.solorecord.solorecord_backend.outbreak.dto.request.ReviewRequest;
import com.solorecord.solorecord_backend.outbreak.exception.AlertNotFoundException;
import com.solorecord.solorecord_backend.outbreak.exception.InvalidAlertStateException;
import com.solorecord.solorecord_backend.outbreak.service.OutbreakAlertService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OutbreakAlertServiceTest {

    @Mock OutbreakAlertRepository alertRepository;
    @Mock FacilityService facilityService;
    @Mock EventPublisher eventPublisher;
    @InjectMocks OutbreakAlertService service;

    private final UUID facilityId = UUID.randomUUID();
    private final UUID adminId = UUID.randomUUID();
    private final UUID lgaId = UUID.randomUUID();
    private final UUID stateId = UUID.randomUUID();
    private OutbreakAlert alert;
    private UUID alertId;

    @BeforeEach
    void setUp() {
        alert = new OutbreakAlert(TestType.CHOLERA, 2, "Ikeja LGA, Lagos", GeographyScope.LGA, lgaId,
                LocalDateTime.now().minusDays(7), LocalDateTime.now());
        alertId = UUID.randomUUID();
        lenient().when(alertRepository.findById(alertId)).thenReturn(Optional.of(alert));
        lenient().when(facilityService.getFacilityArea(facilityId))
                .thenReturn(new FacilityAreaResponse(lgaId, "Ikeja", stateId, "Lagos"));
    }

    @Test
    void adminInTheAreaCanEscalate() {
        assertEquals(AlertStatus.ESCALATED, service.escalate(alertId, adminId, facilityId).status());
        verify(eventPublisher).publish(any(OutbreakAlertEscalatedEvent.class));
    }

    @Test
    void adminOutsideTheAreaGetsNotFound() {
        UUID other = UUID.randomUUID();
        when(facilityService.getFacilityArea(other))
                .thenReturn(new FacilityAreaResponse(UUID.randomUUID(), "Other", UUID.randomUUID(), "Other"));
        assertThrows(AlertNotFoundException.class, () -> service.escalate(alertId, adminId, other));
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void escalatedAlertCannotBeEscalatedAgain() {
        alert.escalate(adminId);
        assertThrows(InvalidAlertStateException.class, () -> service.escalate(alertId, adminId, facilityId));
    }

    @Test
    void dismissStoresReasonAndWaitsForReview() {
        var response = service.dismiss(alertId, adminId, facilityId, "  duplicate report  ");
        assertEquals(AlertStatus.DISMISSED, response.status());
        assertEquals("duplicate report", response.dismissalReason());
        verify(eventPublisher).publish(any(OutbreakAlertDismissedEvent.class));
    }

    @Test
    void superAdminCanReopenADismissedAlert() {
        alert.dismiss("not real");
        var response = service.review(alertId, UUID.randomUUID(), ReviewRequest.Decision.REOPEN);
        assertEquals(AlertStatus.REOPENED, response.status());
        verify(eventPublisher).publish(any(OutbreakAlertReviewedEvent.class));
    }

    @Test
    void confirmingKeepsItDismissed() {
        alert.dismiss("not real");
        var response = service.review(alertId, UUID.randomUUID(), ReviewRequest.Decision.CONFIRM_DISMISSAL);
        assertEquals(AlertStatus.DISMISSED, response.status());
        assertEquals(OutbreakAlert.DECISION_DISMISSAL_CONFIRMED, response.reviewDecision());
    }

    @Test
    void onlyAnUnreviewedDismissalCanBeReviewed() {
        assertThrows(InvalidAlertStateException.class,
                () -> service.review(alertId, UUID.randomUUID(), ReviewRequest.Decision.REOPEN));
    }
}
