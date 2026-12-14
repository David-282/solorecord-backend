package com.solorecord.solorecord_backend.integration;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Clinical records through the real application: consent is required for every read and write. */
class ClinicalTest extends IntegrationTestBase {

    private static final String DIAGNOSIS = "{\"condition\":\"Malaria\",\"notes\":\"Fever for three days\"}";
    private static final String PRESCRIPTION = "{\"medication\":\"Artemether\",\"dosage\":\"80mg\",\"duration\":\"3 days\"}";
    private static final String ALLERGY = "{\"allergen\":\"Penicillin\",\"severity\":\"SEVERE\"}";
    private static final String VISIT_NOTE = "{\"bloodPressure\":\"120/80\",\"temperature\":37.2,\"heartRate\":78,"
            + "\"notes\":\"Routine check\"}";

    private static String base(UUID patientId) {
        return "/api/v1/clinical/patients/" + patientId;
    }

    @Test
    void nothingCanBeReadOrWrittenWithoutActiveConsent() throws Exception {
        Facility facility = createFacility(lga(2, 0));
        Patient patient = createPatient();

        // no grant at all
        postJson(base(patient.id()) + "/diagnoses", facility.doctorToken(), DIAGNOSIS, 403);
        postJson(base(patient.id()) + "/prescriptions", facility.doctorToken(), PRESCRIPTION, 403);
        postJson(base(patient.id()) + "/allergies", facility.doctorToken(), ALLERGY, 403);
        postJson(base(patient.id()) + "/visit-notes", facility.doctorToken(), VISIT_NOTE, 403);
        getJson(base(patient.id()) + "/record", facility.doctorToken(), 403);

        // a request the patient has not approved is not consent
        String grant = postJson("/api/v1/access-grants", facility.doctorToken(),
                "{\"patientId\":\"" + patient.id() + "\"}", 201);
        UUID grantId = uuid(grant, "$.grantId");
        getJson(base(patient.id()) + "/record", facility.doctorToken(), 403);

        // approved: allowed
        patchJson("/api/v1/access-grants/" + grantId + "/approve", patient.token(), null, 204);
        postJson(base(patient.id()) + "/diagnoses", facility.doctorToken(), DIAGNOSIS, 201);
        getJson(base(patient.id()) + "/record", facility.doctorToken(), 200);

        // revoked: refused again
        patchJson("/api/v1/access-grants/" + grantId + "/revoke", patient.token(), null, 204);
        postJson(base(patient.id()) + "/diagnoses", facility.doctorToken(), DIAGNOSIS, 403);
        getJson(base(patient.id()) + "/record", facility.doctorToken(), 403);

        // every refused attempt was audited
        String denied = getJson("/api/v1/audit?action=ACCESS_ATTEMPT_DENIED&patientId=" + patient.id() + "&size=100",
                superToken(), 200);
        assertTrue(count(denied, "$.content") >= 6, "each refused attempt should leave an audit row");
    }

    @Test
    void consentBelongsToOneDoctorAtOneFacility() throws Exception {
        Facility granted = createFacility(lga(3, 0));
        Facility other = createFacility(lga(4, 0));
        Patient patient = createPatient();
        grantAccess(granted, patient);

        getJson(base(patient.id()) + "/record", granted.doctorToken(), 200);
        getJson(base(patient.id()) + "/record", other.doctorToken(), 403);
        postJson(base(patient.id()) + "/diagnoses", other.doctorToken(), DIAGNOSIS, 403);
    }

    @Test
    void entriesAreSavedWithServerSetFieldsAndLinksAreChecked() throws Exception {
        Facility facility = createFacility(lga(5, 0));
        Patient patient = createPatient();
        grantAccess(facility, patient);

        // doctor and facility come from the token, whatever the request body says
        String diagnosis = postJson(base(patient.id()) + "/diagnoses", facility.doctorToken(),
                "{\"condition\":\"Malaria\",\"notes\":\"Fever\",\"doctorId\":\"" + UUID.randomUUID()
                        + "\",\"facilityId\":\"" + UUID.randomUUID() + "\"}", 201);
        assertEquals(facility.doctorId(), uuid(diagnosis, "$.doctorId"));
        assertEquals(facility.id(), uuid(diagnosis, "$.facilityId"));
        assertNotNull(str(diagnosis, "$.diagnosedAt"));
        UUID diagnosisId = uuid(diagnosis, "$.id");

        // a prescription can be linked to this patient's diagnosis, but not to a made-up one
        String linked = postJson(base(patient.id()) + "/prescriptions", facility.doctorToken(),
                "{\"medication\":\"Artemether\",\"dosage\":\"80mg\",\"duration\":\"3 days\",\"diagnosisId\":\""
                        + diagnosisId + "\"}", 201);
        assertEquals(diagnosisId, uuid(linked, "$.diagnosisId"));
        postJson(base(patient.id()) + "/prescriptions", facility.doctorToken(),
                "{\"medication\":\"Artemether\",\"dosage\":\"80mg\",\"duration\":\"3 days\",\"diagnosisId\":\""
                        + UUID.randomUUID() + "\"}", 400);
        // a diagnosis can only cite a completed test result that belongs to this patient
        postJson(base(patient.id()) + "/diagnoses", facility.doctorToken(),
                "{\"condition\":\"Malaria\",\"testResultId\":\"" + UUID.randomUUID() + "\"}", 400);

        postJson(base(patient.id()) + "/allergies", facility.doctorToken(), ALLERGY, 201);
        postJson(base(patient.id()) + "/visit-notes", facility.doctorToken(), VISIT_NOTE, 201);

        // bad input is rejected
        postJson(base(patient.id()) + "/diagnoses", facility.doctorToken(), "{\"condition\":\"\"}", 400);
        postJson(base(patient.id()) + "/visit-notes", facility.doctorToken(),
                "{\"bloodPressure\":\"high\",\"notes\":\"x\"}", 400);
        postJson(base(patient.id()) + "/visit-notes", facility.doctorToken(),
                "{\"temperature\":60,\"notes\":\"x\"}", 400);

        // the doctor and the patient see the same record: only the valid entries were stored
        String doctorView = getJson(base(patient.id()) + "/record", facility.doctorToken(), 200);
        String patientView = getJson("/api/v1/clinical/me/record", patient.token(), 200);
        for (String view : new String[]{doctorView, patientView}) {
            assertEquals(1, count(view, "$.diagnoses"));
            assertEquals(1, count(view, "$.prescriptions"));
            assertEquals(1, count(view, "$.allergies"));
            assertEquals(1, count(view, "$.visitNotes"));
        }
    }

    @Test
    void rolesAndAuditTrail() throws Exception {
        Facility facility = createFacility(lga(6, 0));
        Patient patient = createPatient();
        grantAccess(facility, patient);

        // only doctors write and read through the doctor endpoints, only patients use /me
        postJson(base(patient.id()) + "/diagnoses", facility.labToken(), DIAGNOSIS, 403);
        postJson(base(patient.id()) + "/diagnoses", patient.token(), DIAGNOSIS, 403);
        postJson(base(patient.id()) + "/diagnoses", null, DIAGNOSIS, 401);
        getJson("/api/v1/clinical/me/record", facility.doctorToken(), 403);

        // viewing a record is audited, and the patient can see who looked at theirs
        getJson(base(patient.id()) + "/record", facility.doctorToken(), 200);
        String trail = getJson("/api/v1/audit/me?size=100", patient.token(), 200);
        assertTrue(trail.contains("RECORD_VIEWED"), "the patient's trail should show the doctor viewing the record");
        assertTrue(trail.contains(facility.doctorId().toString()));
        // ... but never the clinical content
        assertFalse(trail.contains("Malaria"));
    }
}
