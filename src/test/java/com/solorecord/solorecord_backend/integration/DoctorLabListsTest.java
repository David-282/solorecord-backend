package com.solorecord.solorecord_backend.integration;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** A doctor's inbox of results routed to them, the reviewed flag, and the list of orders they placed. */
class DoctorLabListsTest extends IntegrationTestBase {

    private static final String LAB = "/api/v1/lab";
    private static final String ASSIGNED = LAB + "/results/assigned";
    private static final String MY_ORDERS = LAB + "/orders/mine";

    /** The doctor orders a test and the technician enters and completes it. Returns the result id. */
    private UUID orderedCompletedResult(Facility facility, Patient patient) throws Exception {
        String order = postJson(LAB + "/orders", facility.doctorToken(),
                "{\"patientId\":\"" + patient.id() + "\",\"testType\":\"MALARIA\"}", 201);
        String result = postJson(LAB + "/orders/" + uuid(order, "$.id") + "/results", facility.labToken(),
                "{\"resultValue\":\"seen\",\"positive\":false}", 201);
        UUID resultId = uuid(result, "$.id");
        patchJson(LAB + "/results/" + resultId + "/complete", facility.labToken(), null, 200);
        return resultId;
    }

    @Test
    void assignedResultsInboxAndReviewedFlag() throws Exception {
        Facility facility = createFacility(lga(12, 1));
        Patient patient = createPatient();
        grantAccess(facility, patient);

        UUID ordered = orderedCompletedResult(facility, patient);
        // a pending result is not in the inbox
        String pendingOrder = postJson(LAB + "/orders", facility.doctorToken(),
                "{\"patientId\":\"" + patient.id() + "\",\"testType\":\"MALARIA\"}", 201);
        postJson(LAB + "/orders/" + uuid(pendingOrder, "$.id") + "/results", facility.labToken(),
                "{\"resultValue\":\"wip\",\"positive\":true}", 201);
        // a walk-in result only appears once the admin routes it to this doctor
        UUID walkIn = enterResult(facility.labToken(), patient.id(), "MALARIA", false, true);

        String inbox = getJson(ASSIGNED, facility.doctorToken(), 200);
        assertEquals(1, count(inbox, "$"));
        assertEquals(ordered, uuid(inbox, "$[0].id"));
        assertEquals("null", str(inbox, "$[0].reviewedAt"));

        patchJson(LAB + "/results/" + walkIn + "/reviewer", facility.adminToken(),
                "{\"doctorId\":\"" + facility.doctorId() + "\"}", 200);
        assertEquals(2, count(getJson(ASSIGNED, facility.doctorToken(), 200), "$"));

        // marking reviewed sets the time, and repeating it keeps the first one
        String first = patchJson(LAB + "/results/" + ordered + "/reviewed", facility.doctorToken(), null, 200);
        String reviewedAt = str(first, "$.reviewedAt");
        assertNotEquals("null", reviewedAt);
        String again = patchJson(LAB + "/results/" + ordered + "/reviewed", facility.doctorToken(), null, 200);
        assertEquals(reviewedAt, str(again, "$.reviewedAt"));

        // the filter splits the inbox
        String unreviewed = getJson(ASSIGNED + "?status=UNREVIEWED", facility.doctorToken(), 200);
        assertEquals(1, count(unreviewed, "$"));
        assertEquals(walkIn, uuid(unreviewed, "$[0].id"));
        String reviewed = getJson(ASSIGNED + "?status=REVIEWED", facility.doctorToken(), 200);
        assertEquals(1, count(reviewed, "$"));
        assertEquals(ordered, uuid(reviewed, "$[0].id"));
        getJson(ASSIGNED + "?status=nonsense", facility.doctorToken(), 400);

        // the review is audited against the patient
        String audit = getJson("/api/v1/audit?action=TEST_RESULT_REVIEWED&patientId=" + patient.id(), superToken(), 200);
        assertEquals(1, count(audit, "$.content"));
    }

    @Test
    void inboxAndReviewRespectRolesOwnershipAndConsent() throws Exception {
        Facility facility = createFacility(lga(12, 2));
        Facility other = createFacility(lga(13, 1));
        Patient patient = createPatient();
        UUID grantId = grantAccess(facility, patient);
        UUID resultId = orderedCompletedResult(facility, patient);

        // only doctors
        getJson(ASSIGNED, facility.labToken(), 403);
        getJson(ASSIGNED, facility.adminToken(), 403);
        getJson(ASSIGNED, null, 401);
        patchJson(LAB + "/results/" + resultId + "/reviewed", facility.labToken(), null, 403);

        // another doctor sees nothing of it and cannot review it
        assertEquals(0, count(getJson(ASSIGNED, other.doctorToken(), 200), "$"));
        patchJson(LAB + "/results/" + resultId + "/reviewed", other.doctorToken(), null, 404);
        patchJson(LAB + "/results/" + UUID.randomUUID() + "/reviewed", facility.doctorToken(), null, 404);

        // once the patient revokes access the result leaves the inbox and cannot be reviewed
        patchJson("/api/v1/access-grants/" + grantId + "/revoke", patient.token(), null, 204);
        assertEquals(0, count(getJson(ASSIGNED, facility.doctorToken(), 200), "$"));
        patchJson(LAB + "/results/" + resultId + "/reviewed", facility.doctorToken(), null, 403);
        String denied = getJson("/api/v1/audit?action=ACCESS_ATTEMPT_DENIED&patientId=" + patient.id(), superToken(), 200);
        assertTrue(count(denied, "$.content") >= 1);
    }

    @Test
    void doctorSeesOwnOrdersAndMasksPatientAfterAccessIsGone() throws Exception {
        Facility facility = createFacility(lga(13, 2));
        Facility other = createFacility(lga(14, 1));
        Patient patient = createPatient();
        UUID grantId = grantAccess(facility, patient);

        String pending = postJson(LAB + "/orders", facility.doctorToken(),
                "{\"patientId\":\"" + patient.id() + "\",\"testType\":\"MALARIA\"}", 201);
        UUID pendingId = uuid(pending, "$.id");
        orderedCompletedResult(facility, patient); // a second order, fulfilled

        String all = getJson(MY_ORDERS, facility.doctorToken(), 200);
        assertEquals(2, count(all, "$"));
        assertEquals("Paula Patient", str(all, "$[0].patientName"));
        String onlyPending = getJson(MY_ORDERS + "?status=PENDING", facility.doctorToken(), 200);
        assertEquals(1, count(onlyPending, "$"));
        assertEquals(pendingId, uuid(onlyPending, "$[0].id"));
        assertEquals(1, count(getJson(MY_ORDERS + "?status=FULFILLED", facility.doctorToken(), 200), "$"));
        getJson(MY_ORDERS + "?status=nonsense", facility.doctorToken(), 400);

        // roles, and another doctor's orders stay private
        getJson(MY_ORDERS, facility.labToken(), 403);
        getJson(MY_ORDERS, null, 401);
        assertEquals(0, count(getJson(MY_ORDERS, other.doctorToken(), 200), "$"));

        // after revoking, the orders stay but the patient's name is masked
        patchJson("/api/v1/access-grants/" + grantId + "/revoke", patient.token(), null, 204);
        String masked = getJson(MY_ORDERS, facility.doctorToken(), 200);
        assertEquals(2, count(masked, "$"));
        assertFalse(masked.contains("Paula Patient"));
        assertTrue(str(masked, "$[0].patientName").contains("***"));
    }
}
