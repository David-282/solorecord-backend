package com.solorecord.solorecord_backend.integration;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Who can read which audit rows, how filters and paging behave, and that rows never carry clinical content. */
class AuditAccessTest extends IntegrationTestBase {

    private static final String AUDIT = "/api/v1/audit";

    @Test
    void eachAuditViewIsOpenToItsOwnRoleOnly() throws Exception {
        Facility facility = createFacility(lga(34, 0));
        Patient patient = createPatient();

        getJson(AUDIT + "/me", patient.token(), 200);
        getJson(AUDIT + "/me", facility.doctorToken(), 403);
        getJson(AUDIT + "/me", facility.labToken(), 403);
        getJson(AUDIT + "/me", facility.adminToken(), 403);
        getJson(AUDIT + "/me", superToken(), 403);
        getJson(AUDIT + "/me", null, 401);

        getJson(AUDIT + "/facility", facility.adminToken(), 200);
        getJson(AUDIT + "/facility", facility.doctorToken(), 403);
        getJson(AUDIT + "/facility", patient.token(), 403);
        getJson(AUDIT + "/facility", superToken(), 403);

        getJson(AUDIT, superToken(), 200);
        getJson(AUDIT, facility.adminToken(), 403);
        getJson(AUDIT, facility.doctorToken(), 403);
        getJson(AUDIT, patient.token(), 403);
        getJson(AUDIT, null, 401);
    }

    @Test
    void facilityAdminSeesOnlyTheirOwnFacilitysActivity() throws Exception {
        Facility facility = createFacility(lga(35, 0));
        Facility other = createFacility(lga(36, 0));
        Patient patient = createPatient();
        grantAccess(facility, patient);
        postJson("/api/v1/clinical/patients/" + patient.id() + "/diagnoses", facility.doctorToken(),
                "{\"condition\":\"Malaria\",\"notes\":\"Fever\"}", 201);

        String mine = getJson(AUDIT + "/facility?size=100", facility.adminToken(), 200);
        assertTrue(count(mine, "$.content[?(@.action=='DIAGNOSIS_RECORDED')]") >= 1);
        assertEquals(0, count(mine, "$.content[?(@.facilityId!='" + facility.id() + "')]"),
                "every row must belong to the admin's own facility");

        String theirs = getJson(AUDIT + "/facility?size=100", other.adminToken(), 200);
        assertEquals(0, count(theirs, "$.content[?(@.action=='DIAGNOSIS_RECORDED')]"));
    }

    @Test
    void superAdminCanFilterByActionPatientAndActor() throws Exception {
        Facility facility = createFacility(lga(36, 1));
        Patient patient = createPatient();
        Patient bystander = createPatient();
        grantAccess(facility, patient);
        postJson("/api/v1/clinical/patients/" + patient.id() + "/diagnoses", facility.doctorToken(),
                "{\"condition\":\"Malaria\",\"notes\":\"Fever\"}", 201);

        String byAction = getJson(AUDIT + "?action=DIAGNOSIS_RECORDED&patientId=" + patient.id() + "&size=100", superToken(), 200);
        assertEquals(1, count(byAction, "$.content"));
        assertEquals("DIAGNOSIS_RECORDED", str(byAction, "$.content[0].action"));
        assertEquals(facility.doctorId(), uuid(byAction, "$.content[0].actorUserId"));

        String byActor = getJson(AUDIT + "?actorUserId=" + facility.doctorId() + "&size=100", superToken(), 200);
        assertTrue(count(byActor, "$.content") >= 1);
        assertEquals(0, count(byActor, "$.content[?(@.actorUserId!='" + facility.doctorId() + "')]"));

        String none = getJson(AUDIT + "?patientId=" + bystander.id() + "&action=DIAGNOSIS_RECORDED", superToken(), 200);
        assertEquals(0, count(none, "$.content"));
    }

    @Test
    void pageSizeIsCappedAndBadPagingIsHandled() throws Exception {
        String big = getJson(AUDIT + "?size=1000", superToken(), 200);
        assertEquals(100, Integer.parseInt(str(big, "$.size")));
        String small = getJson(AUDIT + "?size=0", superToken(), 200);
        assertEquals(1, Integer.parseInt(str(small, "$.size")));
        getJson(AUDIT + "?page=0&size=2", superToken(), 200);
    }

    @Test
    void auditRowsNameTheActorButCarryNoClinicalContent() throws Exception {
        Facility facility = createFacility(lga(34, 1));
        Patient patient = createPatient();
        grantAccess(facility, patient);
        postJson("/api/v1/clinical/patients/" + patient.id() + "/diagnoses", facility.doctorToken(),
                "{\"condition\":\"Zebra fever\",\"notes\":\"Striped rash\"}", 201);

        String rows = getJson(AUDIT + "?patientId=" + patient.id() + "&size=100", superToken(), 200);
        assertFalse(rows.contains("Zebra") || rows.contains("Striped"), "audit rows must not hold clinical content");
        assertEquals("Dan Doctor", str(rows, "$.content[?(@.action=='DIAGNOSIS_RECORDED')].actorName[0]"));

        // the patient sees the same trail about their own record
        String own = getJson(AUDIT + "/me?size=100", patient.token(), 200);
        assertTrue(count(own, "$.content[?(@.action=='DIAGNOSIS_RECORDED')]") >= 1);
    }

    @Test
    void staffChangesAreAudited() throws Exception {
        Facility facility = createFacility(lga(35, 1));
        String path = "/api/v1/users/" + facility.doctorId();
        patchJson(path + "/deactivate", facility.adminToken(), null, 204);
        patchJson(path + "/reactivate", facility.adminToken(), null, 204);

        String rows = getJson(AUDIT + "?actorUserId=" + uuidOfAdmin(facility) + "&size=100", superToken(), 200);
        assertTrue(count(rows, "$.content[?(@.action=='STAFF_DEACTIVATED')]") >= 1);
        assertTrue(count(rows, "$.content[?(@.action=='STAFF_REACTIVATED')]") >= 1);
    }

    private UUID uuidOfAdmin(Facility facility) throws Exception {
        return loginUserId(facility.adminEmail(), PASSWORD);
    }
}
