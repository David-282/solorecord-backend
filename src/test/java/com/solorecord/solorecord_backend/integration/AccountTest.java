package com.solorecord.solorecord_backend.integration;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** What the frontend needs to show who is signed in: names and facility at login and from /users/me. */
class AccountTest extends IntegrationTestBase {

    private static final String ME = "/api/v1/users/me";

    private static Object field(String json, String name) {
        return ((Map<?, ?>) JsonPath.read(json, "$")).get(name);
    }

    private String login(String email, String password) throws Exception {
        return postJson("/api/v1/auth/login", null,
                "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}", 200);
    }

    @Test
    void loginAndMeShowTheStaffMembersNameAndFacility() throws Exception {
        Facility facility = createFacility(lga(36, 2));

        String login = login(facility.doctorEmail(), PASSWORD);
        assertEquals("Dan Doctor", str(login, "$.fullName"));
        assertEquals(facility.id().toString(), str(login, "$.facilityId"));
        assertTrue(str(login, "$.facilityName").contains("Fixture Hospital"));

        String me = getJson(ME, facility.doctorToken(), 200);
        assertEquals("Dan Doctor", str(me, "$.fullName"));
        assertEquals(facility.doctorEmail(), str(me, "$.email"));
        assertEquals("DOCTOR", str(me, "$.role"));
        assertEquals("ACTIVE", str(me, "$.status"));
        assertEquals(facility.id().toString(), str(me, "$.facilityId"));
        assertEquals(str(login, "$.facilityName"), str(me, "$.facilityName"));

        String lab = getJson(ME, facility.labToken(), 200);
        assertEquals("Lola Lab", str(lab, "$.fullName"));
        assertEquals("LAB_TECHNICIAN", str(lab, "$.role"));

        String admin = getJson(ME, facility.adminToken(), 200);
        assertEquals("Ada Admin", str(admin, "$.fullName"));
        assertEquals("FACILITY_ADMIN", str(admin, "$.role"));
    }

    @Test
    void usersWithoutAFacilityHaveNone() throws Exception {
        Patient patient = createPatient();
        String me = getJson(ME, patient.token(), 200);
        assertEquals("Paula Patient", str(me, "$.fullName"));
        assertEquals("PATIENT", str(me, "$.role"));
        assertNull(field(me, "facilityId"));
        assertNull(field(me, "facilityName"));

        String patientLogin = login(patient.email(), PASSWORD);
        assertEquals("Paula Patient", str(patientLogin, "$.fullName"));
        assertNull(field(patientLogin, "facilityName"));

        String superAdmin = login(SUPER_ADMIN_EMAIL, SUPER_ADMIN_PASSWORD);
        assertNull(field(superAdmin, "facilityId"));
        assertNull(field(getJson(ME, superToken(), 200), "facilityName"));
    }

    @Test
    void aPatientWhoHasNotCompletedTheirProfileCanStillSeeTheirOwnAccount() throws Exception {
        String email = unique("fresh") + "@fixture.test";
        postJson("/api/v1/auth/register", null, """
                {"fullName":"Fresh Patient","email":"%s","rawPassword":"%s","phoneNumber":"08055555555"}
                """.formatted(email, PASSWORD), 200);
        String otp = eventually(() -> mail.latestCode(email), "registration code for " + email);
        postJson("/api/v1/auth/verify-otp", null, "{\"email\":\"" + email + "\",\"otp\":\"" + otp + "\"}", 200);
        String token = loginToken(email, PASSWORD);

        getJson("/api/v1/clinical/me/record", token, 403); // the gate is still closed for everything else
        assertEquals("Fresh Patient", str(getJson(ME, token, 200), "$.fullName"));
    }

    @Test
    void meNeedsASignIn() throws Exception {
        getJson(ME, null, 401);
        getJson(ME, "not-a-token", 401);
    }
}
