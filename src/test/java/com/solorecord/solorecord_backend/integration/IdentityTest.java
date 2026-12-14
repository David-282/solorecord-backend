package com.solorecord.solorecord_backend.integration;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Registration, one-time codes, login, activation of invited accounts, and staff management. */
class IdentityTest extends IntegrationTestBase {

    private static final String AUTH = "/api/v1/auth";

    private String registerBody(String email, String password) {
        return "{\"fullName\":\"Test Person\",\"email\":\"" + email + "\",\"rawPassword\":\"" + password
                + "\",\"phoneNumber\":\"08066666666\"}";
    }

    private String loginBody(String email, String password) {
        return "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}";
    }

    private String verifyBody(String email, String otp) {
        return "{\"email\":\"" + email + "\",\"otp\":\"" + otp + "\"}";
    }

    @Test
    void registrationCodeAndLogin() throws Exception {
        String email = unique("reg") + "@identity.test";

        // bad input is rejected before anything is created
        postJson(AUTH + "/register", null, registerBody(email, "short"), 400);
        postJson(AUTH + "/register", null, registerBody("not-an-email", PASSWORD), 400);
        postJson(AUTH + "/register", null, "{\"email\":\"" + email + "\"}", 400);
        postJson(AUTH + "/register", null, "{not json", 400);

        postJson(AUTH + "/register", null, registerBody(email, PASSWORD), 200);
        postJson(AUTH + "/register", null, registerBody(email.toUpperCase(), PASSWORD), 409); // same address, any case

        // not verified yet: the right password still cannot log in
        postJson(AUTH + "/login", null, loginBody(email, PASSWORD), 403);

        // the code must be six digits, and a wrong code is refused
        String code = eventually(() -> mail.latestCode(email), "registration code");
        postJson(AUTH + "/verify-otp", null, verifyBody(email, "12"), 400);
        postJson(AUTH + "/verify-otp", null, verifyBody(email, "000000"), 401);
        postJson(AUTH + "/verify-otp", null, verifyBody(email, code), 200);
        postJson(AUTH + "/verify-otp", null, verifyBody(email, code), 401); // a code works once

        // login: token, role, id and email come back; the email is case-insensitive
        String login = postJson(AUTH + "/login", null, loginBody(email.toUpperCase(), PASSWORD), 200);
        assertFalse(str(login, "$.token").isBlank());
        assertEquals("PATIENT", str(login, "$.role"));
        assertEquals(email, str(login, "$.email"));
        assertNotNull(uuid(login, "$.userId"));

        // a wrong password and an unknown email look the same, so nobody can probe for accounts
        String wrongPassword = postJson(AUTH + "/login", null, loginBody(email, "Wrong#Pass123"), 401);
        String unknown = postJson(AUTH + "/login", null, loginBody(unique("nobody") + "@identity.test", PASSWORD), 401);
        assertEquals(str(wrongPassword, "$.message"), str(unknown, "$.message"));
        postJson(AUTH + "/login", null, "{\"email\":\"\",\"password\":\"\"}", 400);
    }

    @Test
    void tooManyWrongCodesLocksTheCode() throws Exception {
        String email = unique("lock") + "@identity.test";
        postJson(AUTH + "/register", null, registerBody(email, PASSWORD), 200);
        String code = eventually(() -> mail.latestCode(email), "registration code");

        for (int i = 0; i < 5; i++) {
            postJson(AUTH + "/verify-otp", null, verifyBody(email, "000000"), 401);
        }
        // the sixth attempt is refused even with the right code
        postJson(AUTH + "/verify-otp", null, verifyBody(email, code), 429);
    }

    @Test
    void invitedAccountsActivateWithAnEmailedCode() throws Exception {
        String adminEmail = unique("invited") + "@identity.test";
        UUID lgaId = lga(17, 0);
        String application = postJson("/api/v1/facilities/apply", null, """
                {"facilityName":"%s","addressLine":"1 Road","lgaId":"%s","licenseNumber":"%s",
                 "adminFullName":"Ada Admin","adminEmail":"%s","adminPhone":"08011111111"}
                """.formatted(unique("Invited Hospital"), lgaId, unique("LIC"), adminEmail), 201);
        patchJson("/api/v1/admin/facilities/" + uuid(application, "$.id") + "/approve", superToken(), null, 204);

        // before activation the account cannot be used
        postJson(AUTH + "/login", null, loginBody(adminEmail, PASSWORD), 401);

        // asking for a code never reveals whether the account exists
        String unknownEmail = unique("ghost") + "@identity.test";
        postJson(AUTH + "/activation/request-code", null, "{\"email\":\"" + unknownEmail + "\"}", 200);
        postJson(AUTH + "/activation/request-code", null, "{\"email\":\"not-an-email\"}", 400);
        postJson(AUTH + "/activation/request-code", null, "{\"email\":\"" + SUPER_ADMIN_EMAIL + "\"}", 200);
        settle();
        assertTrue(mail.sentTo(unknownEmail).isEmpty(), "no code goes to an address with no account");
        assertNull(mail.latestCode(SUPER_ADMIN_EMAIL), "no code goes to an account that is already active");

        postJson(AUTH + "/activation/request-code", null, "{\"email\":\"" + adminEmail + "\"}", 200);
        String code = eventually(() -> mail.latestCode(adminEmail), "activation code");
        String activate = "{\"email\":\"" + adminEmail + "\",\"otp\":\"%s\",\"password\":\"%s\"}";
        postJson(AUTH + "/activation/activate", null, activate.formatted("000000", PASSWORD), 401);
        postJson(AUTH + "/activation/activate", null, activate.formatted(code, "short"), 400);
        postJson(AUTH + "/activation/activate", null, activate.formatted(code, PASSWORD), 204);

        String login = postJson(AUTH + "/login", null, loginBody(adminEmail, PASSWORD), 200);
        assertEquals("FACILITY_ADMIN", str(login, "$.role"));
        // the code is spent, and an active account gets no new one
        postJson(AUTH + "/activation/activate", null, activate.formatted(code, "Another#Pass123"), 401);
    }

    @Test
    void activationCodeRequestsAreRateLimited() throws Exception {
        String email = unique("limit") + "@identity.test";
        for (int i = 0; i < 10; i++) {
            postJson(AUTH + "/activation/request-code", null, "{\"email\":\"" + email + "\"}", 200);
        }
        postJson(AUTH + "/activation/request-code", null, "{\"email\":\"" + email + "\"}", 429);
    }

    @Test
    void facilityAdminManagesOwnStaffOnly() throws Exception {
        Facility facility = createFacility(lga(18, 0));
        Facility other = createFacility(lga(19, 0));
        Patient patient = createPatient();
        UUID adminId = loginUserId(facility.adminEmail(), PASSWORD);
        String doctorPath = "/api/v1/users/" + facility.doctorId();

        // the staff list shows this facility's staff only
        String staff = getJson("/api/v1/users/facility", facility.adminToken(), 200);
        assertTrue(staff.contains(facility.doctorId().toString()));
        assertFalse(getJson("/api/v1/users/facility", other.adminToken(), 200).contains(facility.doctorId().toString()));

        // adding staff: valid roles only, no duplicates, admins only
        String newEmail = unique("newdoc") + "@identity.test";
        String staffBody = "{\"email\":\"%s\",\"fullName\":\"New Doc\",\"phoneNumber\":\"08077777777\",\"role\":\"%s\"}";
        postJson("/api/v1/users/staff", facility.adminToken(), staffBody.formatted(newEmail, "SUPER_ADMIN"), 400);
        postJson("/api/v1/users/staff", facility.adminToken(), staffBody.formatted("bad-email", "DOCTOR"), 400);
        postJson("/api/v1/users/staff", facility.adminToken(), staffBody.formatted(newEmail, "DOCTOR"), 201);
        postJson("/api/v1/users/staff", facility.adminToken(), staffBody.formatted(newEmail, "DOCTOR"), 409);
        postJson("/api/v1/users/staff", facility.doctorToken(), staffBody.formatted(unique("x") + "@identity.test", "DOCTOR"), 403);
        postJson("/api/v1/users/staff", null, staffBody.formatted(unique("x") + "@identity.test", "DOCTOR"), 401);

        // deactivation: not your own account, not another facility's staff, not non-staff
        patchJson("/api/v1/users/" + adminId + "/deactivate", facility.adminToken(), null, 403);
        patchJson(doctorPath + "/deactivate", other.adminToken(), null, 404);
        patchJson("/api/v1/users/" + patient.id() + "/deactivate", facility.adminToken(), null, 404);
        patchJson(doctorPath + "/deactivate", facility.doctorToken(), null, 403);

        patchJson(doctorPath + "/deactivate", facility.adminToken(), null, 204);
        patchJson(doctorPath + "/deactivate", facility.adminToken(), null, 409);
        assertTrue(getJson("/api/v1/users/facility", facility.adminToken(), 200).contains("INACTIVE"));
        // a deactivated account cannot log in
        String doctorEmail = firstOf(getJson("/api/v1/users/facility", facility.adminToken(), 200),
                "$[?(@.id=='" + facility.doctorId() + "')].email");
        postJson(AUTH + "/login", null, loginBody(doctorEmail, PASSWORD), 403);

        patchJson(doctorPath + "/activate", facility.adminToken(), null, 204);
        patchJson(doctorPath + "/activate", facility.adminToken(), null, 409);
        postJson(AUTH + "/login", null, loginBody(doctorEmail, PASSWORD), 200);
    }
}
