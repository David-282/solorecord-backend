package com.solorecord.solorecord_backend.audit.listener;

import com.solorecord.solorecord_backend.audit.service.AuditLogService;
import com.solorecord.solorecord_backend.events.model.*;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import static com.solorecord.solorecord_backend.audit.data.model.AuditActions.*;

/**
 * Synchronous on purpose: each entry is written inside the publisher's transaction, so an action
 * cannot commit without its audit entry. Details never carry clinical content. The one exception
 * is a denied attempt, written in its own transaction because the attempt is rolled back.
 */
@Component
@RequiredArgsConstructor
public class AuditListener {

    private static final Logger log = LoggerFactory.getLogger(AuditListener.class);

    private final AuditLogService audit;

    @EventListener
    public void on(AccessRequestedEvent e) {
        audit.log(e.doctorId(), ACCESS_REQUESTED, "AccessGrant", e.grantId(), e.patientId(), e.facilityId(), null);
    }

    @EventListener
    public void on(AccessApprovedEvent e) {
        audit.log(e.patientId(), ACCESS_GRANTED, "AccessGrant", e.grantId(), e.patientId(), e.facilityId(), null);
    }

    @EventListener
    public void on(AccessDeniedEvent e) {
        audit.log(e.patientId(), ACCESS_DENIED, "AccessGrant", e.grantId(), e.patientId(), e.facilityId(), null);
    }

    @EventListener
    public void on(AccessRevokedEvent e) {
        audit.log(e.patientId(), ACCESS_REVOKED, "AccessGrant", e.grantId(), e.patientId(), e.facilityId(), null);
    }

    @EventListener
    public void on(DiagnosisRecordedEvent e) {
        audit.log(e.doctorId(), DIAGNOSIS_RECORDED, "Diagnosis", e.recordId(), e.patientId(), e.facilityId(), null);
    }

    @EventListener
    public void on(PrescriptionRecordedEvent e) {
        audit.log(e.doctorId(), PRESCRIPTION_RECORDED, "Prescription", e.recordId(), e.patientId(), e.facilityId(), null);
    }

    @EventListener
    public void on(AllergyRecordedEvent e) {
        audit.log(e.doctorId(), ALLERGY_RECORDED, "Allergy", e.recordId(), e.patientId(), e.facilityId(), null);
    }

    @EventListener
    public void on(VisitNoteRecordedEvent e) {
        audit.log(e.doctorId(), VISIT_NOTE_RECORDED, "VisitNote", e.recordId(), e.patientId(), e.facilityId(), null);
    }

    @EventListener
    public void on(RecordViewedEvent e) {
        audit.log(e.viewerId(), RECORD_VIEWED, e.recordType(), e.patientId(), e.patientId(), e.facilityId(), null);
    }

    @EventListener
    public void on(PatientLookedUpEvent e) {
        // The patient is not recorded: a failed lookup has no patient, and a match is not a record view.
        audit.log(e.doctorId(), PATIENT_LOOKUP, "Patient", null, null, e.facilityId(),
                e.matched() ? "match found" : "no match");
    }

    @EventListener
    public void on(LabOrderCreatedEvent e) {
        audit.log(e.doctorId(), TEST_ORDERED, "TestOrder", e.orderId(), e.patientId(), e.facilityId(), null);
    }

    @EventListener
    public void on(TestResultEnteredEvent e) {
        audit.log(e.labTechId(), TEST_RESULT_ENTERED, "TestResult", e.resultId(), e.patientId(), e.facilityId(), null);
    }

    @EventListener
    public void on(TestResultCompletedEvent e) {
        audit.log(e.labTechId(), TEST_RESULT_COMPLETED, "TestResult", e.resultId(), e.patientId(), e.facilityId(), null);
    }

    @EventListener
    public void on(TestResultAssignedEvent e) {
        audit.log(e.adminId(), TEST_RESULT_ROUTED, "TestResult", e.resultId(), null, e.facilityId(), null);
    }

    @EventListener
    public void on(TestResultReviewedEvent e) {
        audit.log(e.doctorId(), TEST_RESULT_REVIEWED, "TestResult", e.resultId(), e.patientId(), e.facilityId(), null);
    }

    @EventListener
    public void on(FacilityApprovedEvent e) {
        audit.log(e.reviewedBy(), FACILITY_APPROVED, "Facility", e.facilityId(), null, e.facilityId(), null);
    }

    @EventListener
    public void on(FacilityRejectedEvent e) {
        audit.log(e.reviewedBy(), FACILITY_REJECTED, "Facility", e.facilityId(), null, e.facilityId(), null);
    }

    @EventListener
    public void on(StaffOnboardedEvent e) {
        audit.log(e.facilityAdminId(), STAFF_ONBOARDED, "User", e.staffId(), null, e.facilityId(), null);
    }

    @EventListener
    public void on(StaffDeactivatedEvent e) {
        audit.log(e.adminId(), STAFF_DEACTIVATED, "User", e.staffId(), null, e.facilityId(), null);
    }

    @EventListener
    public void on(StaffReactivatedEvent e) {
        audit.log(e.adminId(), STAFF_REACTIVATED, "User", e.staffId(), null, e.facilityId(), null);
    }

    @EventListener
    public void on(OutbreakAlertRaisedEvent e) {
        audit.log(SYSTEM_ACTOR, OUTBREAK_ALERT_RAISED, "OutbreakAlert", e.alertId(), null, null, null);
    }

    @EventListener
    public void on(OutbreakAlertEscalatedEvent e) {
        audit.log(e.adminId(), OUTBREAK_ALERT_ESCALATED, "OutbreakAlert", e.alertId(), null, e.facilityId(), null);
    }

    @EventListener
    public void on(OutbreakAlertDismissedEvent e) {
        audit.log(e.adminId(), OUTBREAK_ALERT_DISMISSED, "OutbreakAlert", e.alertId(), null, e.facilityId(), null);
    }

    @EventListener
    public void on(OutbreakAlertReviewedEvent e) {
        audit.log(e.superAdminId(), OUTBREAK_ALERT_REVIEWED, "OutbreakAlert", e.alertId(), null, null, e.decision());
    }

    @EventListener
    public void on(AccessAttemptDeniedEvent e) {
        try {
            audit.logInNewTransaction(e.doctorId(), ACCESS_ATTEMPT_DENIED, "Patient", e.patientId(),
                    e.patientId(), e.facilityId(), "Tried to " + e.attempted());
        } catch (RuntimeException ex) {
            // The caller is about to get a 403. A logging failure must not turn that into a 500.
            log.error("Could not write denied-attempt audit entry: {}", ex.getMessage());
        }
    }
}
