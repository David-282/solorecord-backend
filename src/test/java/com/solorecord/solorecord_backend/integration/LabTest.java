package com.solorecord.solorecord_backend.integration;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Lab orders and results through the real application. MALARIA is used where an outbreak alert is not wanted. */
class LabTest extends IntegrationTestBase {

    private static final String ORDERS = "/api/v1/lab/orders";
    private static final String RESULTS = "/api/v1/lab/results";

    private String orderBody(UUID patientId, String type) {
        return "{\"patientId\":\"" + patientId + "\",\"testType\":\"" + type + "\",\"notes\":\"Fever\"}";
    }

    private String resultBody(String value, boolean positive) {
        return "{\"resultValue\":\"" + value + "\",\"positive\":" + positive + "}";
    }

    @Test
    void orderedTestGoesFromOrderToCompletedResult() throws Exception {
        Facility facility = createFacility(lga(7, 0));
        Patient patient = createPatient();
        grantAccess(facility, patient);

        // the doctor orders; doctor and facility come from the token
        String order = postJson(ORDERS, facility.doctorToken(), orderBody(patient.id(), "MALARIA"), 201);
        UUID orderId = uuid(order, "$.id");
        assertEquals("PENDING", str(order, "$.status"));
        assertEquals(facility.doctorId(), uuid(order, "$.doctorId"));
        assertEquals(facility.id(), uuid(order, "$.facilityId"));

        // the queue is for lab technicians
        assertTrue(getJson(ORDERS + "/pending", facility.labToken(), 200).contains(orderId.toString()));
        getJson(ORDERS + "/pending", facility.doctorToken(), 403);

        // the technician enters a result: type and ordering doctor come from the order
        String result = postJson(ORDERS + "/" + orderId + "/results", facility.labToken(), resultBody("Parasites seen", true), 201);
        UUID resultId = uuid(result, "$.id");
        assertEquals("PENDING", str(result, "$.status"));
        assertEquals(orderId, uuid(result, "$.testOrderId"));
        assertEquals("MALARIA", str(result, "$.testType"));
        assertEquals(facility.doctorId(), uuid(result, "$.reviewingDoctorId"));
        // a second result for the same order is refused
        postJson(ORDERS + "/" + orderId + "/results", facility.labToken(), resultBody("again", true), 409);

        // while pending it can be edited, and nobody sees it yet
        String edited = patchJson(RESULTS + "/" + resultId, facility.labToken(), resultBody("Corrected", false), 200);
        assertEquals("Corrected", str(edited, "$.resultValue"));
        assertEquals("false", str(edited, "$.positive"));
        assertEquals(0, count(getJson("/api/v1/lab/me/results", patient.token(), 200), "$"));
        assertEquals(0, count(getJson("/api/v1/lab/patients/" + patient.id() + "/results", facility.doctorToken(), 200), "$"));

        // completing fulfils the order and freezes the result
        String completed = patchJson(RESULTS + "/" + resultId + "/complete", facility.labToken(), null, 200);
        assertEquals("COMPLETED", str(completed, "$.status"));
        assertNotNull(str(completed, "$.completedAt"));
        assertFalse(getJson(ORDERS + "/pending", facility.labToken(), 200).contains(orderId.toString()),
                "a fulfilled order leaves the queue");
        patchJson(RESULTS + "/" + resultId, facility.labToken(), resultBody("Too late", true), 409);
        patchJson(RESULTS + "/" + resultId + "/complete", facility.labToken(), null, 409);

        // the doctor (with consent) and the patient now see it
        assertEquals(1, count(getJson("/api/v1/lab/patients/" + patient.id() + "/results", facility.doctorToken(), 200), "$"));
        assertEquals(1, count(getJson("/api/v1/lab/me/results", patient.token(), 200), "$"));
    }

    @Test
    void orderAndResultRules() throws Exception {
        Facility facility = createFacility(lga(8, 0));
        Facility other = createFacility(lga(9, 0));
        Patient patient = createPatient();

        // no consent, no order and no results view; the attempts are audited
        postJson(ORDERS, facility.doctorToken(), orderBody(patient.id(), "MALARIA"), 403);
        getJson("/api/v1/lab/patients/" + patient.id() + "/results", facility.doctorToken(), 403);
        String denied = getJson("/api/v1/audit?action=ACCESS_ATTEMPT_DENIED&patientId=" + patient.id(), superToken(), 200);
        assertTrue(count(denied, "$.content") >= 2);

        grantAccess(facility, patient);
        // OTHER needs a name, which is stored trimmed and lower-case
        postJson(ORDERS, facility.doctorToken(), orderBody(patient.id(), "OTHER"), 400);
        String other1 = postJson(ORDERS, facility.doctorToken(),
                "{\"patientId\":\"" + patient.id() + "\",\"testType\":\"OTHER\",\"otherTestName\":\"  Rare Panel \"}", 201);
        assertEquals("rare panel", str(other1, "$.otherTestName"));
        postJson(ORDERS, facility.doctorToken(), "{\"patientId\":\"" + patient.id() + "\"}", 400);

        // another facility's technician cannot see or touch this facility's orders and results
        String order = postJson(ORDERS, facility.doctorToken(), orderBody(patient.id(), "MALARIA"), 201);
        UUID orderId = uuid(order, "$.id");
        assertFalse(getJson(ORDERS + "/pending", other.labToken(), 200).contains(orderId.toString()));
        postJson(ORDERS + "/" + orderId + "/results", other.labToken(), resultBody("x", true), 404);
        String result = postJson(ORDERS + "/" + orderId + "/results", facility.labToken(), resultBody("x", true), 201);
        UUID resultId = uuid(result, "$.id");
        patchJson(RESULTS + "/" + resultId, other.labToken(), resultBody("y", true), 404);
        patchJson(RESULTS + "/" + resultId + "/complete", other.labToken(), null, 404);

        // input must be complete, and roles are enforced
        postJson(ORDERS + "/" + orderId + "/results", facility.labToken(), "{\"resultValue\":\"\",\"positive\":true}", 400);
        postJson(RESULTS, facility.labToken(),
                "{\"patientId\":\"" + patient.id() + "\",\"testType\":\"MALARIA\",\"resultValue\":\"x\"}", 400);
        postJson(RESULTS, facility.doctorToken(),
                "{\"patientId\":\"" + patient.id() + "\",\"testType\":\"MALARIA\",\"resultValue\":\"x\",\"positive\":true}", 403);
        postJson(ORDERS, facility.labToken(), orderBody(patient.id(), "MALARIA"), 403);
        postJson(ORDERS, null, orderBody(patient.id(), "MALARIA"), 401);
    }

    @Test
    void labInitiatedResultIsRoutedToADoctorByTheFacilityAdmin() throws Exception {
        Facility facility = createFacility(lga(10, 0));
        Facility other = createFacility(lga(11, 0));
        Patient patient = createPatient();

        // a walk-in result needs no order and no consent from the technician's side, only a real patient
        postJson(RESULTS, facility.labToken(), "{\"patientId\":\"" + UUID.randomUUID()
                + "\",\"testType\":\"MALARIA\",\"resultValue\":\"x\",\"positive\":true}", 404);
        String entered = postJson(RESULTS, facility.labToken(), "{\"patientId\":\"" + patient.id()
                + "\",\"testType\":\"OTHER\",\"otherTestName\":\" Rare Panel \",\"resultValue\":\"x\",\"positive\":false}", 201);
        UUID resultId = uuid(entered, "$.id");
        assertEquals("rare panel", str(entered, "$.otherTestName"));
        assertEquals("null", str(entered, "$.testOrderId"));
        assertEquals("null", str(entered, "$.reviewingDoctorId"));

        String route = "{\"doctorId\":\"" + facility.doctorId() + "\"}";
        // only completed results can be routed
        patchJson(RESULTS + "/" + resultId + "/reviewer", facility.adminToken(), route, 409);
        patchJson(RESULTS + "/" + resultId + "/complete", facility.labToken(), null, 200);

        // only the facility admin of that facility, and only to an active doctor of that facility
        patchJson(RESULTS + "/" + resultId + "/reviewer", facility.doctorToken(), route, 403);
        patchJson(RESULTS + "/" + resultId + "/reviewer", other.adminToken(), route, 404);
        patchJson(RESULTS + "/" + resultId + "/reviewer", facility.adminToken(),
                "{\"doctorId\":\"" + UUID.randomUUID() + "\"}", 400);
        String routed = patchJson(RESULTS + "/" + resultId + "/reviewer", facility.adminToken(), route, 200);
        assertEquals(facility.doctorId(), uuid(routed, "$.reviewingDoctorId"));

        // a result that came from an order already has its doctor and cannot be routed
        grantAccess(facility, patient);
        String order = postJson(ORDERS, facility.doctorToken(), orderBody(patient.id(), "MALARIA"), 201);
        String ordered = postJson(ORDERS + "/" + uuid(order, "$.id") + "/results", facility.labToken(), resultBody("x", true), 201);
        UUID orderedResultId = uuid(ordered, "$.id");
        patchJson(RESULTS + "/" + orderedResultId + "/complete", facility.labToken(), null, 200);
        patchJson(RESULTS + "/" + orderedResultId + "/reviewer", facility.adminToken(), route, 409);
    }
}
