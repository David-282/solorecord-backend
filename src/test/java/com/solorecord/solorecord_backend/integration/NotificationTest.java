package com.solorecord.solorecord_backend.integration;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Which email goes to whom for each event, that emails carry no clinical content, and how failures are retried. */
class NotificationTest extends IntegrationTestBase {

    private static final String REQUESTED = "A doctor has requested access to your record";
    private static final String APPROVED = "Access to a patient record was approved";
    private static final String DECLINED = "Access to a patient record was declined";
    private static final String REVOKED = "Access to a patient record was revoked";
    private static final String UPDATED = "Your medical record was updated";
    private static final String RESULT_READY = "A test result is ready for review";

    private boolean got(String email, String subject) {
        return mail.sentTo(email).stream().anyMatch(m -> m.subject().equals(subject));
    }

    private long countOf(String email, String subject) {
        return mail.sentTo(email).stream().filter(m -> m.subject().equals(subject)).count();
    }

    private String bodyOf(String email, String subject) {
        return mail.sentTo(email).stream().filter(m -> m.subject().equals(subject)).findFirst().orElseThrow().body();
    }

    private void waitFor(String email, String subject) throws InterruptedException {
        eventually(() -> got(email, subject) ? true : null, "'" + subject + "' to " + email);
    }

    @Test
    void accessRequestsAndAnswersAreEmailed() throws Exception {
        Facility facility = createFacility(lga(26, 0));
        Patient patient = createPatient();

        String grant = postJson("/api/v1/access-grants", facility.doctorToken(),
                "{\"patientId\":\"" + patient.id() + "\"}", 201);
        UUID grantId = uuid(grant, "$.grantId");
        waitFor(patient.email(), REQUESTED);
        assertTrue(bodyOf(patient.email(), REQUESTED).contains("Dan Doctor"));

        patchJson("/api/v1/access-grants/" + grantId + "/approve", patient.token(), null, 204);
        waitFor(facility.doctorEmail(), APPROVED);

        patchJson("/api/v1/access-grants/" + grantId + "/revoke", patient.token(), null, 204);
        waitFor(facility.doctorEmail(), REVOKED);

        String second = postJson("/api/v1/access-grants", facility.doctorToken(),
                "{\"patientId\":\"" + patient.id() + "\"}", 201);
        patchJson("/api/v1/access-grants/" + uuid(second, "$.grantId") + "/deny", patient.token(), null, 204);
        waitFor(facility.doctorEmail(), DECLINED);
    }

    @Test
    void patientIsToldWhenTheirRecordIsUpdatedWithoutAnyClinicalContent() throws Exception {
        Facility facility = createFacility(lga(27, 0));
        Patient patient = createPatient();
        grantAccess(facility, patient);

        postJson("/api/v1/clinical/patients/" + patient.id() + "/diagnoses", facility.doctorToken(),
                "{\"condition\":\"Zebra fever\",\"notes\":\"Striped rash\"}", 201);
        waitFor(patient.email(), UPDATED);
        String body = bodyOf(patient.email(), UPDATED);
        assertTrue(body.contains("Dan Doctor"));
        assertFalse(body.contains("Zebra") || body.contains("Striped"), "emails must not carry clinical content");
    }

    @Test
    void doctorIsEmailedWhenAResultIsReadyOrRouted() throws Exception {
        Facility facility = createFacility(lga(28, 0));
        Patient patient = createPatient();
        grantAccess(facility, patient);

        // an ordered result tells the ordering doctor when it is completed
        String order = postJson("/api/v1/lab/orders", facility.doctorToken(),
                "{\"patientId\":\"" + patient.id() + "\",\"testType\":\"MALARIA\"}", 201);
        String result = postJson("/api/v1/lab/orders/" + uuid(order, "$.id") + "/results", facility.labToken(),
                "{\"resultValue\":\"x\",\"positive\":false}", 201);
        assertEquals(0, countOf(facility.doctorEmail(), RESULT_READY), "nothing is sent while the result is pending");
        patchJson("/api/v1/lab/results/" + uuid(result, "$.id") + "/complete", facility.labToken(), null, 200);
        waitFor(facility.doctorEmail(), RESULT_READY);
        assertEquals(1, countOf(facility.doctorEmail(), RESULT_READY));

        // a walk-in result has no doctor yet, so nobody is told until the admin routes it
        UUID walkIn = enterResult(facility.labToken(), patient.id(), "MALARIA", false, true);
        settle();
        assertEquals(1, countOf(facility.doctorEmail(), RESULT_READY));
        patchJson("/api/v1/lab/results/" + walkIn + "/reviewer", facility.adminToken(),
                "{\"doctorId\":\"" + facility.doctorId() + "\"}", 200);
        eventually(() -> countOf(facility.doctorEmail(), RESULT_READY) == 2 ? true : null, "the routed-result email");
    }

    @Test
    void accountAndFacilityEmails() throws Exception {
        // approval and rejection go to the applicant's admin address
        String approvedAdmin = unique("approved") + "@notify.test";
        String rejectedAdmin = unique("rejected") + "@notify.test";
        String body = """
                {"facilityName":"%s","addressLine":"1 Road","lgaId":"%s","licenseNumber":"%s",
                 "adminFullName":"Ada Admin","adminEmail":"%s","adminPhone":"08011111111"}
                """;
        UUID first = uuid(postJson("/api/v1/facilities/apply", null,
                body.formatted(unique("A"), lga(29, 0), unique("LIC"), approvedAdmin), 201), "$.id");
        UUID second = uuid(postJson("/api/v1/facilities/apply", null,
                body.formatted(unique("B"), lga(29, 1), unique("LIC"), rejectedAdmin), 201), "$.id");

        patchJson("/api/v1/admin/facilities/" + first + "/approve", superToken(), null, 204);
        waitFor(approvedAdmin, "Your facility has been approved on SoloRecord");

        patchJson("/api/v1/admin/facilities/" + second + "/reject", superToken(),
                "{\"rejectionMessage\":\"Licence unreadable\"}", 204);
        waitFor(rejectedAdmin, "Update on your SoloRecord facility application");
        assertTrue(bodyOf(rejectedAdmin, "Update on your SoloRecord facility application").contains("Licence unreadable"));

        // new staff are told to activate
        activateInvited(approvedAdmin);
        String staffEmail = unique("staff") + "@notify.test";
        postJson("/api/v1/users/staff", loginToken(approvedAdmin, PASSWORD),
                "{\"email\":\"" + staffEmail + "\",\"fullName\":\"New Staff\",\"phoneNumber\":\"08099999999\",\"role\":\"LAB_TECHNICIAN\"}", 201);
        waitFor(staffEmail, "Your SoloRecord account is ready to activate");
    }

    @Test
    void outbreakEmailGoesToAdminsInTheAreaOnlyAndNamesNoPatient() throws Exception {
        UUID area = lga(30, 0);
        Facility first = createFacility(area);
        Facility sameArea = createFacility(area);
        Facility otherArea = createFacility(lga(31, 0));
        Patient patient = createPatient();

        enterResult(first.labToken(), patient.id(), "CHOLERA", true, true);
        eventually(() -> mail.sentTo(first.adminEmail()).stream()
                .anyMatch(m -> m.subject().startsWith("Outbreak alert")) ? true : null, "the first admin's alert email");
        eventually(() -> mail.sentTo(sameArea.adminEmail()).stream()
                .anyMatch(m -> m.subject().startsWith("Outbreak alert")) ? true : null, "the second admin's alert email");
        settle();

        assertTrue(mail.sentTo(otherArea.adminEmail()).stream().noneMatch(m -> m.subject().startsWith("Outbreak alert")));
        String alert = mail.sentTo(first.adminEmail()).stream()
                .filter(m -> m.subject().startsWith("Outbreak alert")).findFirst().orElseThrow().body();
        assertTrue(alert.toLowerCase().contains("1 confirmed cholera"));
        assertFalse(alert.contains("Paula"), "the alert email must not name a patient");
    }

    @Test
    void failedSendsAreRetriedAndGiveUpAfterThreeAttempts() throws Exception {
        Facility facility = createFacility(lga(32, 0));

        // two failures, then success on the third attempt
        Patient retried = createPatient();
        int before = mail.attemptsTo(retried.email());
        mail.failNext(retried.email(), 2);
        postJson("/api/v1/access-grants", facility.doctorToken(), "{\"patientId\":\"" + retried.id() + "\"}", 201);
        waitFor(retried.email(), REQUESTED);
        assertEquals(before + 3, mail.attemptsTo(retried.email()));
        mail.stopFailing(retried.email());

        // every attempt fails: three tries, nothing delivered, and the request itself still succeeded
        Facility other = createFacility(lga(33, 0));
        Patient lost = createPatient();
        int lostBefore = mail.attemptsTo(lost.email());
        mail.failNext(lost.email(), 99);
        try {
            String grant = postJson("/api/v1/access-grants", other.doctorToken(),
                    "{\"patientId\":\"" + lost.id() + "\"}", 201);
            eventually(() -> mail.attemptsTo(lost.email()) == lostBefore + 3 ? true : null, "three attempts");
            settle();
            assertEquals(lostBefore + 3, mail.attemptsTo(lost.email()), "it must stop after three attempts");
            assertFalse(got(lost.email(), REQUESTED));
            patchJson("/api/v1/access-grants/" + uuid(grant, "$.grantId") + "/approve", lost.token(), null, 204);
        } finally {
            mail.stopFailing(lost.email());
        }
    }
}
