package com.solorecord.solorecord_backend.integration;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Walk-in tests: the technician finds the patient, the admin routes the result, and both are emailed. */
class WalkInTest extends IntegrationTestBase {

    private static final String LOOKUP = "/api/v1/patients/lookup";
    private static final String UNROUTED = "/api/v1/lab/results/unrouted";
    private static final String ADMIN_SUBJECT = "A walk-in test result needs routing";
    private static final String PATIENT_SUBJECT = "A test result was added to your record";

    private String lookupBody(String nationalId, String dob) {
        return "{\"nationalId\":\"" + nationalId + "\",\"dateOfBirth\":\"" + dob + "\"}";
    }

    private static String entry(UUID id) {
        return "$[?(@.id=='" + id + "')]";
    }

    private long countOf(String email, String subject) {
        return mail.sentTo(email).stream().filter(m -> m.subject().equals(subject)).count();
    }

    @Test
    void aLabTechnicianCanLookUpAPatientUnderTheSameRulesAsADoctor() throws Exception {
        Facility facility = createFacility(lga(28, 2));
        Patient patient = createPatient();
        UUID labTechId = uuid(getJson("/api/v1/users/me", facility.labToken(), 200), "$.id");

        String found = postJson(LOOKUP, facility.labToken(), lookupBody(patient.nationalId(), "1990-05-20"), 200);
        assertEquals(patient.id(), uuid(found, "$.patientId"));
        assertFalse(str(found, "$.name").contains("Paula"), "the name stays masked");

        postJson(LOOKUP, facility.labToken(), lookupBody(patient.nationalId(), "1990-05-21"), 404);
        postJson(LOOKUP, facility.adminToken(), lookupBody(patient.nationalId(), "1990-05-20"), 403);

        // every attempt is audited against the technician
        String audit = getJson("/api/v1/audit?action=PATIENT_LOOKUP&actorUserId=" + labTechId + "&size=100", superToken(), 200);
        assertEquals(2, count(audit, "$.content"));

        // ten attempts in the window, counted per user: the eleventh is refused, the doctor is not affected
        for (int i = 0; i < 8; i++) {
            postJson(LOOKUP, facility.labToken(), lookupBody(unique("NIN"), "1990-05-20"), 404);
        }
        postJson(LOOKUP, facility.labToken(), lookupBody(patient.nationalId(), "1990-05-20"), 429);
        postJson(LOOKUP, facility.doctorToken(), lookupBody(patient.nationalId(), "1990-05-20"), 200);
    }

    @Test
    void theAdminSeesOnlyCompletedWalkInResultsWaitingToBeRouted() throws Exception {
        Facility facility = createFacility(lga(27, 2));
        Facility other = createFacility(lga(26, 2));
        Patient patient = createPatient();
        grantAccess(facility, patient);

        UUID walkIn = enterResult(facility.labToken(), patient.id(), "MALARIA", false, true);
        UUID stillPending = enterResult(facility.labToken(), patient.id(), "MALARIA", false, false);

        String order = postJson("/api/v1/lab/orders", facility.doctorToken(),
                "{\"patientId\":\"" + patient.id() + "\",\"testType\":\"MALARIA\"}", 201);
        UUID ordered = uuid(postJson("/api/v1/lab/orders/" + uuid(order, "$.id") + "/results", facility.labToken(),
                "{\"resultValue\":\"x\",\"positive\":false}", 201), "$.id");
        patchJson("/api/v1/lab/results/" + ordered + "/complete", facility.labToken(), null, 200);

        String waiting = getJson(UNROUTED, facility.adminToken(), 200);
        assertEquals(1, count(waiting, "$"), "only the completed walk-in result is waiting");
        assertEquals("Paula Patient", firstOf(waiting, entry(walkIn) + ".patientName"));
        assertEquals("Lola Lab", firstOf(waiting, entry(walkIn) + ".labTechName"));
        assertFalse(waiting.contains(stillPending.toString()));
        assertFalse(waiting.contains(ordered.toString()));

        assertEquals(0, count(getJson(UNROUTED, other.adminToken(), 200), "$"), "another facility sees nothing");

        getJson(UNROUTED, facility.doctorToken(), 403);
        getJson(UNROUTED, facility.labToken(), 403);
        getJson(UNROUTED, patient.token(), 403);
        getJson(UNROUTED, superToken(), 403);
        getJson(UNROUTED, null, 401);

        // once routed it leaves the list
        patchJson("/api/v1/lab/results/" + walkIn + "/reviewer", facility.adminToken(),
                "{\"doctorId\":\"" + facility.doctorId() + "\"}", 200);
        assertEquals(0, count(getJson(UNROUTED, facility.adminToken(), 200), "$"));
    }

    @Test
    void aCompletedWalkInResultEmailsTheAdminAndThePatientWithoutNamingTheTest() throws Exception {
        Facility facility = createFacility(lga(25, 2));
        Patient patient = createPatient();
        grantAccess(facility, patient);

        UUID walkIn = enterResult(facility.labToken(), patient.id(), "MALARIA", true, false);
        settle();
        assertEquals(0, countOf(facility.adminEmail(), ADMIN_SUBJECT), "nothing is sent while the result is pending");
        assertEquals(0, countOf(patient.email(), PATIENT_SUBJECT));

        patchJson("/api/v1/lab/results/" + walkIn + "/complete", facility.labToken(), null, 200);
        eventually(() -> countOf(facility.adminEmail(), ADMIN_SUBJECT) == 1 ? true : null, "the admin's routing email");
        eventually(() -> countOf(patient.email(), PATIENT_SUBJECT) == 1 ? true : null, "the patient's email");

        String body = mail.sentTo(patient.email()).stream()
                .filter(m -> m.subject().equals(PATIENT_SUBJECT)).findFirst().orElseThrow().body();
        assertTrue(body.contains("Paula Patient"));
        assertFalse(body.toLowerCase().contains("malaria") || body.toLowerCase().contains("positive"),
                "the email must not reveal the test or its outcome");
        String adminBody = mail.sentTo(facility.adminEmail()).stream()
                .filter(m -> m.subject().equals(ADMIN_SUBJECT)).findFirst().orElseThrow().body();
        assertFalse(adminBody.contains("Paula"), "the admin email names no patient");

        // an ordered result already has a doctor, so neither of these emails is sent for it
        String order = postJson("/api/v1/lab/orders", facility.doctorToken(),
                "{\"patientId\":\"" + patient.id() + "\",\"testType\":\"MALARIA\"}", 201);
        UUID ordered = uuid(postJson("/api/v1/lab/orders/" + uuid(order, "$.id") + "/results", facility.labToken(),
                "{\"resultValue\":\"x\",\"positive\":false}", 201), "$.id");
        patchJson("/api/v1/lab/results/" + ordered + "/complete", facility.labToken(), null, 200);
        settle();
        assertEquals(1, countOf(facility.adminEmail(), ADMIN_SUBJECT));
        assertEquals(1, countOf(patient.email(), PATIENT_SUBJECT));
    }
}
