package com.solorecord.solorecord_backend.integration;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Names next to the ids, and the patient's own list of every grant. */
class NamesTest extends IntegrationTestBase {

    private static final String GRANTS = "/api/v1/access-grants";

    private static String entry(UUID id, String idField) {
        return "$[?(@." + idField + "=='" + id + "')]";
    }

    @Test
    void grantsShowNamesAndADoctorOnlySeesTheFullPatientNameWhileAccessIsActive() throws Exception {
        Facility facility = createFacility(lga(33, 2));
        Patient patient = createPatient();

        String created = postJson(GRANTS, facility.doctorToken(), "{\"patientId\":\"" + patient.id() + "\"}", 201);
        UUID grantId = uuid(created, "$.grantId");
        assertEquals("Dan Doctor", str(created, "$.doctorName"));
        assertTrue(str(created, "$.facilityName").contains("Fixture Hospital"));
        assertFalse(str(created, "$.patientName").contains("Paula"), "the name stays masked before approval");

        // the patient sees who is asking
        String pending = getJson(GRANTS + "/pending", patient.token(), 200);
        assertEquals("Dan Doctor", firstOf(pending, entry(grantId, "grantId") + ".doctorName"));
        assertEquals("Paula Patient", firstOf(pending, entry(grantId, "grantId") + ".patientName"));

        String waiting = getJson(GRANTS + "/mine", facility.doctorToken(), 200);
        assertFalse(firstOf(waiting, entry(grantId, "grantId") + ".patientName").contains("Paula"));

        patchJson(GRANTS + "/" + grantId + "/approve", patient.token(), null, 204);
        String active = getJson(GRANTS + "/mine", facility.doctorToken(), 200);
        assertEquals("Paula Patient", firstOf(active, entry(grantId, "grantId") + ".patientName"));

        // revoked: the full name goes away again, and the patient still sees the grant in their history
        patchJson(GRANTS + "/" + grantId + "/revoke", patient.token(), null, 204);
        String revoked = getJson(GRANTS + "/mine", facility.doctorToken(), 200);
        assertFalse(firstOf(revoked, entry(grantId, "grantId") + ".patientName").contains("Paula"));
    }

    @Test
    void aPatientSeesEveryGrantInAnyStatusAndNobodyElseCan() throws Exception {
        Facility first = createFacility(lga(32, 2));
        Facility second = createFacility(lga(31, 2));
        Patient patient = createPatient();

        UUID active = grantAccess(first, patient);
        UUID denied = uuid(postJson(GRANTS, second.doctorToken(), "{\"patientId\":\"" + patient.id() + "\"}", 201), "$.grantId");
        patchJson(GRANTS + "/" + denied + "/deny", patient.token(), null, 204);

        String all = getJson(GRANTS, patient.token(), 200);
        assertEquals("GRANTED", firstOf(all, entry(active, "grantId") + ".status"));
        assertEquals("DENIED", firstOf(all, entry(denied, "grantId") + ".status"));
        assertEquals("Dan Doctor", firstOf(all, entry(active, "grantId") + ".doctorName"));
        assertTrue(firstOf(all, entry(denied, "grantId") + ".facilityName").contains("Fixture Hospital"));
        assertEquals(2, count(all, "$"));

        // another patient's list is their own
        assertEquals(0, count(getJson(GRANTS, createPatient().token(), 200), "$"));
        getJson(GRANTS, first.doctorToken(), 403);
        getJson(GRANTS, first.labToken(), 403);
        getJson(GRANTS, first.adminToken(), 403);
        getJson(GRANTS, null, 401);
    }

    @Test
    void labOrdersAndResultsNameThePatientDoctorTechnicianAndFacility() throws Exception {
        Facility facility = createFacility(lga(30, 2));
        Patient patient = createPatient();
        grantAccess(facility, patient);

        String order = postJson("/api/v1/lab/orders", facility.doctorToken(),
                "{\"patientId\":\"" + patient.id() + "\",\"testType\":\"MALARIA\"}", 201);
        UUID orderId = uuid(order, "$.id");
        assertEquals("Paula Patient", str(order, "$.patientName"));
        assertEquals("Dan Doctor", str(order, "$.doctorName"));
        assertTrue(str(order, "$.facilityName").contains("Fixture Hospital"));

        String queue = getJson("/api/v1/lab/orders/pending", facility.labToken(), 200);
        assertEquals("Paula Patient", firstOf(queue, entry(orderId, "id") + ".patientName"));
        assertEquals("Dan Doctor", firstOf(queue, entry(orderId, "id") + ".doctorName"));

        String result = postJson("/api/v1/lab/orders/" + orderId + "/results", facility.labToken(),
                "{\"resultValue\":\"x\",\"positive\":false}", 201);
        UUID resultId = uuid(result, "$.id");
        assertEquals("Lola Lab", str(result, "$.labTechName"));
        assertEquals("Dan Doctor", str(result, "$.reviewingDoctorName"));
        assertEquals("Paula Patient", str(result, "$.patientName"));
        patchJson("/api/v1/lab/results/" + resultId + "/complete", facility.labToken(), null, 200);

        String own = getJson("/api/v1/lab/me/results", patient.token(), 200);
        assertEquals("Lola Lab", firstOf(own, entry(resultId, "id") + ".labTechName"));
        assertTrue(firstOf(own, entry(resultId, "id") + ".facilityName").contains("Fixture Hospital"));
        String doctors = getJson("/api/v1/lab/patients/" + patient.id() + "/results", facility.doctorToken(), 200);
        assertEquals("Dan Doctor", firstOf(doctors, entry(resultId, "id") + ".reviewingDoctorName"));

        // a walk-in result has no reviewing doctor until it is routed
        UUID walkIn = enterResult(facility.labToken(), patient.id(), "MALARIA", false, true);
        String routed = patchJson("/api/v1/lab/results/" + walkIn + "/reviewer", facility.adminToken(),
                "{\"doctorId\":\"" + facility.doctorId() + "\"}", 200);
        assertEquals("Dan Doctor", str(routed, "$.reviewingDoctorName"));
    }

    @Test
    void clinicalEntriesNameTheDoctorAndFacilityForBothReaders() throws Exception {
        Facility facility = createFacility(lga(29, 2));
        Patient patient = createPatient();
        grantAccess(facility, patient);
        String base = "/api/v1/clinical/patients/" + patient.id();

        String diagnosis = postJson(base + "/diagnoses", facility.doctorToken(),
                "{\"condition\":\"Malaria\",\"notes\":\"Fever\"}", 201);
        assertEquals("Dan Doctor", str(diagnosis, "$.doctorName"));
        assertTrue(str(diagnosis, "$.facilityName").contains("Fixture Hospital"));
        postJson(base + "/prescriptions", facility.doctorToken(),
                "{\"medication\":\"Artemether\",\"dosage\":\"80mg\",\"duration\":\"3 days\"}", 201);
        postJson(base + "/allergies", facility.doctorToken(), "{\"allergen\":\"Penicillin\",\"severity\":\"SEVERE\"}", 201);
        postJson(base + "/visit-notes", facility.doctorToken(), "{\"bloodPressure\":\"120/80\",\"temperature\":37.2,\"heartRate\":78,\"notes\":\"Routine check\"}", 201);

        for (String record : new String[]{
                getJson(base + "/record", facility.doctorToken(), 200),
                getJson("/api/v1/clinical/me/record", patient.token(), 200)}) {
            for (String list : new String[]{"diagnoses", "prescriptions", "allergies", "visitNotes"}) {
                assertEquals("Dan Doctor", str(record, "$." + list + "[0].doctorName"), list);
                assertTrue(str(record, "$." + list + "[0].facilityName").contains("Fixture Hospital"), list);
            }
        }
    }
}
