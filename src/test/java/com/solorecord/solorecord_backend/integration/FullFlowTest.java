package com.solorecord.solorecord_backend.integration;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * One story through the whole system: a facility applies, is approved, onboards staff; a patient registers and
 * consents to a doctor; the doctor orders a test; the lab technician records a positive result; an outbreak
 * alert is raised, the admin is emailed and escalates it; and the audit trail shows it all.
 */
class FullFlowTest extends IntegrationTestBase {

    @Test
    void facilityToOutbreakAlert() throws Exception {
        // --- super admin ---
        String superToken = loginToken(SUPER_ADMIN_EMAIL, SUPER_ADMIN_PASSWORD);

        // --- facility applies and is approved ---
        UUID lgaId = lga(3);
        String adminEmail = unique("admin") + "@flow.test";
        String application = postJson("/api/v1/facilities/apply", null, """
                {"facilityName":"%s","addressLine":"1 Test Road","lgaId":"%s","licenseNumber":"%s",
                 "adminFullName":"Ada Admin","adminEmail":"%s","adminPhone":"08011111111"}
                """.formatted(unique("Flow Hospital"), lgaId, unique("LIC"), adminEmail), 201);
        UUID facilityId = uuid(application, "$.id");

        String pending = getJson("/api/v1/admin/facilities/pending", superToken, 200);
        assertTrue(pending.contains(facilityId.toString()), "the new application should be waiting for review");

        patchJson("/api/v1/admin/facilities/" + facilityId + "/approve", superToken, null, 204);

        // --- facility admin activates and onboards staff ---
        activateInvited(adminEmail);
        String adminToken = loginToken(adminEmail, PASSWORD);

        String doctorEmail = unique("doctor") + "@flow.test";
        String labEmail = unique("lab") + "@flow.test";
        postJson("/api/v1/users/staff", adminToken, """
                {"email":"%s","fullName":"Dan Doctor","phoneNumber":"08022222222","role":"DOCTOR"}
                """.formatted(doctorEmail), 201);
        postJson("/api/v1/users/staff", adminToken, """
                {"email":"%s","fullName":"Lola Lab","phoneNumber":"08033333333","role":"LAB_TECHNICIAN"}
                """.formatted(labEmail), 201);
        activateInvited(doctorEmail);
        activateInvited(labEmail);
        String doctorToken = loginToken(doctorEmail, PASSWORD);
        String labToken = loginToken(labEmail, PASSWORD);

        // --- patient registers, verifies, completes profile ---
        String patientEmail = unique("patient") + "@flow.test";
        postJson("/api/v1/auth/register", null, """
                {"fullName":"Paula Patient","email":"%s","rawPassword":"%s","phoneNumber":"08044444444"}
                """.formatted(patientEmail, PASSWORD), 200);
        String otp = eventually(() -> mail.latestCode(patientEmail), "registration code");
        postJson("/api/v1/auth/verify-otp", null,
                "{\"email\":\"" + patientEmail + "\",\"otp\":\"" + otp + "\"}", 200);
        String patientToken = loginToken(patientEmail, PASSWORD);
        UUID patientId = loginUserId(patientEmail, PASSWORD);

        String nationalId = unique("NIN");
        postJson("/api/v1/patients/complete-profile", patientToken, """
                {"nationalId":"%s","dateOfBirth":"1990-05-20","gender":"FEMALE","address":"5 Patient Street"}
                """.formatted(nationalId), 200);

        // --- doctor finds the patient, asks for access, patient approves ---
        String lookup = postJson("/api/v1/patients/lookup", doctorToken, """
                {"nationalId":"%s","dateOfBirth":"%s"}
                """.formatted(nationalId, LocalDate.of(1990, 5, 20)), 200);
        assertEquals(patientId, uuid(lookup, "$.patientId"));
        assertNotEquals("Paula Patient", str(lookup, "$.name"), "the name must be masked for the doctor");

        String grant = postJson("/api/v1/access-grants", doctorToken, "{\"patientId\":\"" + patientId + "\"}", 201);
        UUID grantId = uuid(grant, "$.grantId");
        patchJson("/api/v1/access-grants/" + grantId + "/approve", patientToken, null, 204);

        // --- doctor records a diagnosis and orders a test ---
        postJson("/api/v1/clinical/patients/" + patientId + "/diagnoses", doctorToken,
                "{\"condition\":\"Suspected Lassa fever\",\"notes\":\"Fever and weakness\"}", 201);
        String order = postJson("/api/v1/lab/orders", doctorToken,
                "{\"patientId\":\"" + patientId + "\",\"testType\":\"LASSA_FEVER\"}", 201);
        UUID orderId = uuid(order, "$.id");

        // --- lab technician enters a positive result and completes it ---
        String result = postJson("/api/v1/lab/orders/" + orderId + "/results", labToken,
                "{\"resultValue\":\"Lassa virus detected\",\"positive\":true}", 201);
        UUID resultId = uuid(result, "$.id");
        patchJson("/api/v1/lab/results/" + resultId + "/complete", labToken, null, 200);

        // --- an outbreak alert appears for the admin, who is emailed and escalates ---
        String alerts = eventually(() -> {
            try {
                String body = getJson("/api/v1/outbreak/alerts", adminToken, 200);
                return count(body, "$") > 0 ? body : null;
            } catch (Exception e) {
                return null;
            }
        }, "the outbreak alert");
        assertEquals("LASSA_FEVER", str(alerts, "$[0].condition"));
        assertEquals("OPEN", str(alerts, "$[0].status"));
        assertEquals("1", str(alerts, "$[0].caseCount"));
        UUID alertId = uuid(alerts, "$[0].id");

        eventually(() -> mail.sentTo(adminEmail).stream()
                .anyMatch(m -> m.subject().startsWith("Outbreak alert")), "the outbreak email to the facility admin");

        String escalated = patchJson("/api/v1/outbreak/alerts/" + alertId + "/escalate", adminToken, null, 200);
        assertEquals("ESCALATED", str(escalated, "$.status"));

        // --- the audit trail recorded it ---
        String audit = getJson("/api/v1/audit?action=OUTBREAK_ALERT_ESCALATED&size=100", superToken, 200);
        assertTrue(audit.contains(alertId.toString()), "escalation should be in the audit log");
        String raised = getJson("/api/v1/audit?action=OUTBREAK_ALERT_RAISED&size=100", superToken, 200);
        assertTrue(raised.contains(alertId.toString()), "raising the alert should be in the audit log");
    }
}
