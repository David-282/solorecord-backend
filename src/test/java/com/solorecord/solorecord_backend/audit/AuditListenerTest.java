package com.solorecord.solorecord_backend.audit;

import com.solorecord.solorecord_backend.audit.listener.AuditListener;
import com.solorecord.solorecord_backend.audit.service.AuditLogService;
import com.solorecord.solorecord_backend.events.model.AccessApprovedEvent;
import com.solorecord.solorecord_backend.events.model.AccessAttemptDeniedEvent;
import com.solorecord.solorecord_backend.events.model.AccessRequestedEvent;
import com.solorecord.solorecord_backend.events.model.PatientLookedUpEvent;
import com.solorecord.solorecord_backend.events.model.RecordViewedEvent;
import com.solorecord.solorecord_backend.events.model.TestResultCompletedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class AuditListenerTest {

    private final UUID doctorId = UUID.randomUUID();
    private final UUID patientId = UUID.randomUUID();
    private final UUID facilityId = UUID.randomUUID();

    private AuditLogService audit;
    private AuditListener listener;

    @BeforeEach
    void setUp() {
        audit = mock(AuditLogService.class);
        listener = new AuditListener(audit);
    }

    @Test
    void accessRequestIsAttributedToTheDoctor() {
        UUID grantId = UUID.randomUUID();

        listener.on(AccessRequestedEvent.of(grantId, patientId, doctorId, facilityId));

        verify(audit).log(doctorId, "ACCESS_REQUESTED", "AccessGrant", grantId, patientId, facilityId, null);
    }

    @Test
    void accessApprovalIsAttributedToThePatient() {
        UUID grantId = UUID.randomUUID();

        listener.on(AccessApprovedEvent.of(grantId, patientId, doctorId, facilityId));

        verify(audit).log(patientId, "ACCESS_GRANTED", "AccessGrant", grantId, patientId, facilityId, null);
    }

    @Test
    void recordViewIsLoggedWithTheViewerAndPatient() {
        listener.on(RecordViewedEvent.of(doctorId, patientId, facilityId, "CLINICAL_RECORD"));

        verify(audit).log(doctorId, "RECORD_VIEWED", "CLINICAL_RECORD", patientId, patientId, facilityId, null);
    }

    @Test
    void completedResultIsAttributedToTheLabTech() {
        UUID techId = UUID.randomUUID();
        UUID resultId = UUID.randomUUID();

        listener.on(TestResultCompletedEvent.of(resultId, patientId, facilityId, "MALARIA", null, techId, true));

        verify(audit).log(techId, "TEST_RESULT_COMPLETED", "TestResult", resultId, patientId, facilityId, null);
    }

    @Test
    void lookupDoesNotRecordAPatientAndNeverTheSearchedIdentity() {
        listener.on(PatientLookedUpEvent.of(doctorId, facilityId, false));

        verify(audit).log(eq(doctorId), eq("PATIENT_LOOKUP"), eq("Patient"), isNull(), isNull(), eq(facilityId), eq("no match"));
    }

    @Test
    void deniedAttemptUsesItsOwnTransaction() {
        listener.on(AccessAttemptDeniedEvent.of(doctorId, patientId, facilityId, "view the record"));

        verify(audit).logInNewTransaction(doctorId, "ACCESS_ATTEMPT_DENIED", "Patient", patientId,
                patientId, facilityId, "Tried to view the record");
        verify(audit, never()).log(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void deniedAttemptLoggingFailureDoesNotPropagate() {
        doThrow(new RuntimeException("db down")).when(audit)
                .logInNewTransaction(any(), any(), any(), any(), any(), any(), any());

        assertDoesNotThrow(() ->
                listener.on(AccessAttemptDeniedEvent.of(doctorId, patientId, facilityId, "view the record")));
    }
}
