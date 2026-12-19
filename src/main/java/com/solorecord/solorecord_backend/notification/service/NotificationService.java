package com.solorecord.solorecord_backend.notification.service;

import com.solorecord.solorecord_backend.events.model.*;
import com.solorecord.solorecord_backend.facility.dto.response.AdminContactResponse;
import com.solorecord.solorecord_backend.identity.data.model.AccountStatus;
import com.solorecord.solorecord_backend.identity.dto.response.UserResponse;
import com.solorecord.solorecord_backend.facility.service.FacilityService;
import com.solorecord.solorecord_backend.identity.dto.response.UserContactResponse;
import com.solorecord.solorecord_backend.identity.service.UserService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Builds the email for each event and hands it to the dispatcher. Emails never contain clinical
 * details (no conditions, results or medications): they say that something happened and point
 * the reader back to the app. A lookup failure is logged and swallowed so it cannot affect the
 * action that raised the event.
 */
@Service
@RequiredArgsConstructor
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final NotificationDispatcher dispatcher;
    private final UserService userService;
    private final FacilityService facilityService;

    public void onOtpIssued(OtpIssuedEvent event) {
        guarded("OTP", () -> dispatcher.dispatch(event.email(), null,
                "Your SoloRecord verification code",
                "Your verification code is " + event.otp() + ".\n\n"
                        + "It expires in 10 minutes. If you did not request it, ignore this email."));
    }

    public void onStaffOnboarded(StaffOnboardedEvent event) {
        guarded("staff onboarded", () -> dispatcher.dispatch(event.email(), event.fullName(),
                "Your SoloRecord account is ready to activate",
                "Hello " + event.fullName() + ",\n\n"
                        + event.facilityName() + " has added you to SoloRecord.\n"
                        + "Open SoloRecord, choose account activation, enter this email address to receive a "
                        + "code, and set your password."));
    }

    public void onFacilityApproved(FacilityApprovedEvent event) {
        guarded("facility approved", () -> {
            AdminContactResponse admin = facilityService.getAdminContact(event.facilityId());
            String facility = facilityService.getFacilityName(event.facilityId());
            dispatcher.dispatch(admin.adminEmail(), admin.adminFullName(),
                    "Your facility has been approved on SoloRecord",
                    "Hello " + admin.adminFullName() + ",\n\n"
                            + facility + " has been approved. Open SoloRecord, choose account activation, "
                            + "enter this email address to receive a code, and set your password.");
        });
    }

    public void onFacilityRejected(FacilityRejectedEvent event) {
        guarded("facility rejected", () -> dispatcher.dispatch(event.adminEmail(), event.adminFullName(),
                "Update on your SoloRecord facility application",
                "Hello " + event.adminFullName() + ",\n\n"
                        + "Your application for " + event.facilityName() + " was not approved.\n\n"
                        + "Reason: " + event.rejectionReason() + "\n\n"
                        + "You are welcome to apply again."));
    }

    public void onAccessRequested(AccessRequestedEvent event) {
        guarded("access requested", () -> {
            UserContactResponse patient = userService.getUserContact(event.patientId());
            UserContactResponse doctor = userService.getUserContact(event.doctorId());
            String facility = facilityService.getFacilityName(event.facilityId());
            dispatcher.dispatch(patient.email(), patient.fullName(),
                    "A doctor has requested access to your record",
                    "Hello " + patient.fullName() + ",\n\n"
                            + doctor.fullName() + " at " + facility + " has requested access to your medical "
                            + "record. Open SoloRecord to approve or deny the request.");
        });
    }

    public void onAccessApproved(AccessApprovedEvent event) {
        notifyDoctor("access approved", event.doctorId(), event.patientId(),
                "Access to a patient record was approved",
                "approved your request for access to their record. You can now view it in SoloRecord.");
    }

    public void onAccessDenied(AccessDeniedEvent event) {
        notifyDoctor("access denied", event.doctorId(), event.patientId(),
                "Access to a patient record was declined",
                "declined your request for access to their record.");
    }

    public void onAccessRevoked(AccessRevokedEvent event) {
        notifyDoctor("access revoked", event.doctorId(), event.patientId(),
                "Access to a patient record was revoked",
                "revoked your access to their record. You can no longer view or add to it.");
    }

    public void onRecordUpdated(UUID patientId, UUID doctorId, UUID facilityId) {
        guarded("record updated", () -> {
            UserContactResponse patient = userService.getUserContact(patientId);
            UserContactResponse doctor = userService.getUserContact(doctorId);
            String facility = facilityService.getFacilityName(facilityId);
            dispatcher.dispatch(patient.email(), patient.fullName(),
                    "Your medical record was updated",
                    "Hello " + patient.fullName() + ",\n\n"
                            + doctor.fullName() + " at " + facility + " added to your medical record. "
                            + "Open SoloRecord to view it.");
        });
    }

    public void onTestResultCompleted(TestResultCompletedEvent event) {
        if (event.reviewingDoctorId() != null) {
            notifyResultReady("result ready", event.reviewingDoctorId());
            return;
        }
        // A walk-in result has no doctor yet: the facility admins are asked to route it, and the
        // patient is told something was added. Neither email names the test or the outcome.
        notifyAdminsToRoute(event.facilityId());
        notifyPatientOfWalkInResult(event.patientId(), event.facilityId());
    }

    public void onTestResultAssigned(TestResultAssignedEvent event) {
        notifyResultReady("result assigned", event.doctorId());
    }

    /** Emails every active facility admin in the alert's area. The email carries only counts, never patients. */
    public void onOutbreakAlertRaised(OutbreakAlertRaisedEvent event) {
        guarded("outbreak alert", () -> {
            List<UUID> facilityIds = "STATE".equals(event.geographyScope())
                    ? facilityService.getApprovedFacilityIdsInState(event.geographyId())
                    : facilityService.getApprovedFacilityIdsInLga(event.geographyId());

            for (UUID facilityId : facilityIds) {
                for (UserResponse admin : userService.getUserByFacilityId(facilityId)) {
                    if ("FACILITY_ADMIN".equals(admin.getRole()) && admin.getStatus() == AccountStatus.ACTIVE) {
                        dispatcher.dispatch(admin.getEmail(), admin.getFullName(),
                                "Outbreak alert: " + readable(event.condition()) + " in " + event.geography(),
                                "Hello " + admin.getFullName() + ",\n\n"
                                        + event.caseCount() + " confirmed " + readable(event.condition())
                                        + " case(s) were recorded in " + event.geography() + " between "
                                        + event.windowStart().toLocalDate() + " and "
                                        + event.windowEnd().toLocalDate() + ", which reaches the alert threshold.\n\n"
                                        + "Open SoloRecord to review the alert, then escalate it to the relevant "
                                        + "health authority or dismiss it with a reason.");
                    }
                }
            }
        });
    }

    private static String readable(String condition) {
        return condition.replace('_', ' ').toLowerCase();
    }

    private void notifyAdminsToRoute(UUID facilityId) {
        guarded("walk-in result routing", () -> {
            for (UserResponse admin : userService.getUserByFacilityId(facilityId)) {
                if ("FACILITY_ADMIN".equals(admin.getRole()) && admin.getStatus() == AccountStatus.ACTIVE) {
                    dispatcher.dispatch(admin.getEmail(), admin.getFullName(),
                            "A walk-in test result needs routing",
                            "Hello " + admin.getFullName() + ",\n\n"
                                    + "A lab result was completed at your facility without an ordering doctor. "
                                    + "Open SoloRecord to route it to a doctor for review.");
                }
            }
        });
    }

    private void notifyPatientOfWalkInResult(UUID patientId, UUID facilityId) {
        guarded("walk-in result patient", () -> {
            UserContactResponse patient = userService.getUserContact(patientId);
            String facility = facilityService.getFacilityName(facilityId);
            dispatcher.dispatch(patient.email(), patient.fullName(),
                    "A test result was added to your record",
                    "Hello " + patient.fullName() + ",\n\n"
                            + "A new test result was added to your medical record at " + facility + ". "
                            + "Open SoloRecord to view it. If you did not have a test there, contact the facility.");
        });
    }

    private void notifyResultReady(String label, UUID doctorId) {
        guarded(label, () -> {
            UserContactResponse doctor = userService.getUserContact(doctorId);
            dispatcher.dispatch(doctor.email(), doctor.fullName(),
                    "A test result is ready for review",
                    "Hello " + doctor.fullName() + ",\n\n"
                            + "A lab result is ready for your review. Open SoloRecord to view it.");
        });
    }

    private void notifyDoctor(String label, UUID doctorId, UUID patientId, String subject, String action) {
        guarded(label, () -> {
            UserContactResponse doctor = userService.getUserContact(doctorId);
            UserContactResponse patient = userService.getUserContact(patientId);
            dispatcher.dispatch(doctor.email(), doctor.fullName(), subject,
                    "Hello " + doctor.fullName() + ",\n\n" + patient.fullName() + " " + action);
        });
    }

    private void guarded(String label, Runnable work) {
        try {
            work.run();
        } catch (RuntimeException ex) {
            log.error("Could not prepare '{}' notification: {}", label, ex.getMessage());
        }
    }
}
