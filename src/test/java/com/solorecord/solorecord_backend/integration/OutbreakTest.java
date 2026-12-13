package com.solorecord.solorecord_backend.integration;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Outbreak detection and the alert lifecycle through the real application. Each test uses its own LGA (and
 * its own condition where a rule is involved) so tests cannot affect one another.
 */
class OutbreakTest extends IntegrationTestBase {

    private static final String RULES = "/api/v1/outbreak/rules/";
    private static final String ALERTS = "/api/v1/outbreak/alerts";

    @Test
    void meningitisAlertIsRaisedAtFiveCasesAndUpdatedAtSix() throws Exception {
        Facility facility = createFacility(lga(10));
        Patient patient = createPatient();

        for (int i = 0; i < 4; i++) {
            enterResult(facility.labToken(), patient.id(), "MENINGITIS", true, true);
        }
        settle();
        assertTrue(alertsFor(facility.adminToken(), "MENINGITIS").isEmpty(), "four cases are below the threshold of five");

        enterResult(facility.labToken(), patient.id(), "MENINGITIS", true, true);
        List<Map<String, Object>> raised = eventually(() -> {
            List<Map<String, Object>> a = alertsFor(facility.adminToken(), "MENINGITIS");
            return a.isEmpty() ? null : a;
        }, "the meningitis alert");
        assertEquals(1, raised.size());
        assertEquals(5, ((Number) raised.get(0).get("caseCount")).intValue());
        assertEquals("OPEN", raised.get(0).get("status"));
        Object alertId = raised.get(0).get("id");

        enterResult(facility.labToken(), patient.id(), "MENINGITIS", true, true);
        eventually(() -> {
            List<Map<String, Object>> a = alertsFor(facility.adminToken(), "MENINGITIS");
            return a.size() == 1 && ((Number) a.get(0).get("caseCount")).intValue() == 6 ? a : null;
        }, "the same alert to rise to six cases");
        assertEquals(alertId, alertsFor(facility.adminToken(), "MENINGITIS").get(0).get("id"));
    }

    @Test
    void onlyCompletedPositiveMonitoredResultsAreCounted() throws Exception {
        Facility facility = createFacility(lga(11));
        Patient patient = createPatient();

        enterResult(facility.labToken(), patient.id(), "CHOLERA", false, true);          // negative
        UUID pending = enterResult(facility.labToken(), patient.id(), "CHOLERA", true, false); // not completed
        enterResult(facility.labToken(), patient.id(), "OTHER", true, true);             // never monitored
        settle();
        assertTrue(alertsFor(facility.adminToken(), "CHOLERA").isEmpty(),
                "negative, pending and OTHER results must not raise a cholera alert");

        patchJson("/api/v1/lab/results/" + pending + "/complete", facility.labToken(), null, 200);
        List<Map<String, Object>> raised = eventually(() -> {
            List<Map<String, Object>> a = alertsFor(facility.adminToken(), "CHOLERA");
            return a.isEmpty() ? null : a;
        }, "the cholera alert once a positive result is completed");
        assertEquals(1, ((Number) raised.get(0).get("caseCount")).intValue());
    }

    @Test
    void alertsAreVisibleOnlyToAdminsInTheArea() throws Exception {
        UUID areaA = lga(12);
        Facility first = createFacility(areaA);
        Facility sameArea = createFacility(areaA);
        Facility otherArea = createFacility(lga(13));
        Patient patient = createPatient();

        enterResult(first.labToken(), patient.id(), "LASSA_FEVER", true, true);
        Object alertId = eventually(() -> {
            List<Map<String, Object>> a = alertsFor(first.adminToken(), "LASSA_FEVER");
            return a.isEmpty() ? null : a.get(0).get("id");
        }, "the alert for the first facility's admin");

        // another admin in the same LGA sees it and can act on it
        assertEquals(1, alertsFor(sameArea.adminToken(), "LASSA_FEVER").size());
        // an admin in a different LGA cannot see it, open it or act on it
        assertTrue(alertsFor(otherArea.adminToken(), "LASSA_FEVER").stream().noneMatch(a -> alertId.equals(a.get("id"))));
        getJson(ALERTS + "/" + alertId, otherArea.adminToken(), 404);
        patchJson(ALERTS + "/" + alertId + "/escalate", otherArea.adminToken(), null, 404);
        // roles that are not admins cannot list alerts at all
        getJson(ALERTS, first.doctorToken(), 403);
        getJson(ALERTS, first.labToken(), 403);
        // the super admin sees every alert
        getJson(ALERTS + "/" + alertId, superToken(), 200);

        // the other admin in the area can escalate it
        String escalated = patchJson(ALERTS + "/" + alertId + "/escalate", sameArea.adminToken(), null, 200);
        assertEquals("ESCALATED", str(escalated, "$.status"));
    }

    @Test
    void dismissalGoesToTheSuperAdminWhoCanConfirmOrReopen() throws Exception {
        // path 1: dismissal confirmed, then a new case starts a fresh alert
        Facility facility = createFacility(lga(14));
        Patient patient = createPatient();
        enterResult(facility.labToken(), patient.id(), "CHOLERA", true, true);
        Object firstId = eventually(() -> {
            List<Map<String, Object>> a = alertsFor(facility.adminToken(), "CHOLERA");
            return a.isEmpty() ? null : a.get(0).get("id");
        }, "the cholera alert");

        patchJson(ALERTS + "/" + firstId + "/dismiss", facility.adminToken(), "{\"reason\":\"  \"}", 400);
        String dismissed = patchJson(ALERTS + "/" + firstId + "/dismiss", facility.adminToken(),
                "{\"reason\":\"Duplicate report\"}", 200);
        assertEquals("DISMISSED", str(dismissed, "$.status"));
        assertEquals("Duplicate report", str(dismissed, "$.dismissalReason"));
        patchJson(ALERTS + "/" + firstId + "/escalate", facility.adminToken(), null, 409);
        patchJson(ALERTS + "/" + firstId + "/review", facility.adminToken(), "{\"decision\":\"REOPEN\"}", 403);

        String confirmed = patchJson(ALERTS + "/" + firstId + "/review", superToken(),
                "{\"decision\":\"CONFIRM_DISMISSAL\"}", 200);
        assertEquals("DISMISSED", str(confirmed, "$.status"));
        patchJson(ALERTS + "/" + firstId + "/review", superToken(), "{\"decision\":\"REOPEN\"}", 409);

        enterResult(facility.labToken(), patient.id(), "CHOLERA", true, true);
        List<Map<String, Object>> both = eventually(() -> {
            List<Map<String, Object>> a = alertsFor(facility.adminToken(), "CHOLERA");
            return a.size() == 2 ? a : null;
        }, "a fresh alert after the dismissal was confirmed");
        assertEquals(1, both.stream().filter(a -> "OPEN".equals(a.get("status"))).count());

        // path 2: dismissal reopened, then escalated
        Facility other = createFacility(lga(15));
        Patient patient2 = createPatient();
        enterResult(other.labToken(), patient2.id(), "CHOLERA", true, true);
        Object secondId = eventually(() -> {
            List<Map<String, Object>> a = alertsFor(other.adminToken(), "CHOLERA");
            return a.isEmpty() ? null : a.get(0).get("id");
        }, "the second cholera alert");
        patchJson(ALERTS + "/" + secondId + "/dismiss", other.adminToken(), "{\"reason\":\"Looks like a lab error\"}", 200);
        String reopened = patchJson(ALERTS + "/" + secondId + "/review", superToken(), "{\"decision\":\"REOPEN\"}", 200);
        assertEquals("REOPENED", str(reopened, "$.status"));
        String escalated = patchJson(ALERTS + "/" + secondId + "/escalate", other.adminToken(), null, 200);
        assertEquals("ESCALATED", str(escalated, "$.status"));
        patchJson(ALERTS + "/" + secondId + "/escalate", other.adminToken(), null, 409);
        patchJson(ALERTS + "/" + secondId + "/review", superToken(), "{\"decision\":\"REOPEN\"}", 409);
    }

    @Test
    void rulesAreManagedBySuperAdminAndStateScopeCountsAcrossLgas() throws Exception {
        Facility facilityA = createFacility(lga(1, 20));
        Facility facilityB = createFacility(lga(1, 21));
        Patient patient = createPatient();

        // seeded rules are readable by the super admin only
        String rules = getJson("/api/v1/outbreak/rules", superToken(), 200);
        assertEquals(5, ((Number) ((List<?>) com.jayway.jsonpath.JsonPath
                .read(rules, "$[?(@.condition=='MENINGITIS')].minCaseCount")).get(0)).intValue());
        getJson("/api/v1/outbreak/rules", facilityA.adminToken(), 403);
        putJson(RULES + "TYPHOID", facilityA.adminToken(), "{\"minCaseCount\":2,\"timeWindowDays\":7,\"geographyScope\":\"STATE\"}", 403);
        // invalid rules are rejected
        putJson(RULES + "OTHER", superToken(), "{\"minCaseCount\":1,\"timeWindowDays\":7,\"geographyScope\":\"LGA\"}", 400);
        putJson(RULES + "TYPHOID", superToken(), "{\"minCaseCount\":0,\"timeWindowDays\":7,\"geographyScope\":\"LGA\"}", 400);

        try {
            String changed = putJson(RULES + "TYPHOID", superToken(),
                    "{\"minCaseCount\":2,\"timeWindowDays\":7,\"geographyScope\":\"STATE\"}", 200);
            assertEquals("STATE", str(changed, "$.geographyScope"));

            // one case in each of two LGAs of the same state reaches the state-wide minimum of two
            enterResult(facilityA.labToken(), patient.id(), "TYPHOID", true, true);
            settle();
            assertTrue(alertsFor(facilityA.adminToken(), "TYPHOID").isEmpty(), "one case is below the minimum of two");
            enterResult(facilityB.labToken(), patient.id(), "TYPHOID", true, true);

            List<Map<String, Object>> alert = eventually(() -> {
                List<Map<String, Object>> a = alertsFor(facilityA.adminToken(), "TYPHOID");
                return a.isEmpty() ? null : a;
            }, "the state-wide typhoid alert");
            assertEquals("STATE", alert.get(0).get("geographyScope"));
            assertEquals(2, ((Number) alert.get(0).get("caseCount")).intValue());
            // admins in both LGAs of the state see the same alert
            assertEquals(alert.get(0).get("id"), alertsFor(facilityB.adminToken(), "TYPHOID").get(0).get("id"));
        } finally {
            putJson(RULES + "TYPHOID", superToken(),
                    "{\"minCaseCount\":10,\"timeWindowDays\":14,\"geographyScope\":\"LGA\"}", 200);
        }
    }
}
