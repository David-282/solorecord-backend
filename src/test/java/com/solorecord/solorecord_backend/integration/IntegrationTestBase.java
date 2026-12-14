package com.solorecord.solorecord_backend.integration;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.util.UUID;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * Runs the whole application against the real Postgres and Redis (locally from docker compose, in CI from
 * the service containers). Only the email channel is replaced, so tests can read codes and check who was emailed.
 */
@SpringBootTest(properties = {
        "app.super-admin.email=superadmin@solorecord.test",
        "app.super-admin.password=SuperAdmin#12345",
        "app.notification.retry.initial-delay-ms=10"
})
public abstract class IntegrationTestBase {

    protected static final String SUPER_ADMIN_EMAIL = "superadmin@solorecord.test";
    protected static final String SUPER_ADMIN_PASSWORD = "SuperAdmin#12345";
    protected static final String PASSWORD = "Str0ngPass#2026";

    @Autowired
    private WebApplicationContext context;
    @Autowired
    protected CapturingSender mail;

    protected MockMvc mvc;

    @BeforeEach
    void buildMvc() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    // ---------- HTTP helpers: each returns the response body and fails if the status is not the expected one ----------

    protected String getJson(String path, String token, int status) throws Exception {
        return call(get(path), token, null, status);
    }

    protected String postJson(String path, String token, String json, int status) throws Exception {
        return call(post(path), token, json, status);
    }

    protected String patchJson(String path, String token, String json, int status) throws Exception {
        return call(patch(path), token, json, status);
    }

    protected String putJson(String path, String token, String json, int status) throws Exception {
        return call(put(path), token, json, status);
    }

    private String call(MockHttpServletRequestBuilder request, String token, String json, int status) throws Exception {
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        MvcResult result = mvc.perform(request).andReturn();
        String body = result.getResponse().getContentAsString();
        assertEquals(status, result.getResponse().getStatus(),
                request + " answered " + result.getResponse().getStatus() + ": " + body);
        return body;
    }

    protected static String str(String json, String path) {
        Object value = JsonPath.read(json, path);
        return String.valueOf(value);
    }

    /** First value of a filtered path such as $[?(@.id=='x')].email, which JsonPath returns as a list. */
    protected static String firstOf(String json, String path) {
        java.util.List<?> values = JsonPath.read(json, path);
        assertFalse(values.isEmpty(), "nothing matched " + path);
        return String.valueOf(values.get(0));
    }

    protected static UUID uuid(String json, String path) {
        return UUID.fromString(str(json, path));
    }

    protected static int count(String json, String path) {
        Object value = JsonPath.read(json, path);
        return value instanceof java.util.Collection<?> c ? c.size() : ((Number) value).intValue();
    }

    // ---------- waiting for background work (emails, outbreak detection) ----------

    protected static <T> T eventually(Supplier<T> check, String what) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            T value = check.get();
            if (value != null && !Boolean.FALSE.equals(value)) {
                return value;
            }
            Thread.sleep(200);
        }
        return fail("Timed out waiting for " + what);
    }

    // ---------- shared set-up steps ----------

    protected static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    protected String loginToken(String email, String password) throws Exception {
        String body = postJson("/api/v1/auth/login",
                null, "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}", 200);
        return str(body, "$.token");
    }

    protected UUID loginUserId(String email, String password) throws Exception {
        String body = postJson("/api/v1/auth/login",
                null, "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}", 200);
        return uuid(body, "$.userId");
    }

    /** Returns the id of the LGA at this position in the first state's list. Different test classes use different positions so their outbreak counts never mix. */
    protected UUID lga(int position) throws Exception {
        return lga(0, position);
    }

    /** Same, but in the state at this position, so a test can keep its alerts away from every other test's state. */
    protected UUID lga(int statePosition, int position) throws Exception {
        String states = getJson("/api/v1/location/states", null, 200);
        String stateId = str(states, "$[" + statePosition + "].stateId");
        String lgas = getJson("/api/v1/location/states/" + stateId + "/lgas", null, 200);
        return uuid(lgas, "$[" + position + "].lgaId");
    }

    /** Sends the activation code and finishes activation for an invited account (facility admin or staff). */
    protected void activateInvited(String email) throws Exception {
        postJson("/api/v1/auth/activation/request-code", null, "{\"email\":\"" + email + "\"}", 200);
        String code = eventually(() -> mail.latestCode(email), "activation code for " + email);
        postJson("/api/v1/auth/activation/activate", null,
                "{\"email\":\"" + email + "\",\"otp\":\"" + code + "\",\"password\":\"" + PASSWORD + "\"}", 204);
    }

    // ---------- fixtures: a working facility, a patient, lab results, alerts ----------

    protected record Facility(UUID id, String adminEmail, String adminToken, String doctorToken, String labToken,
                              UUID doctorId, String doctorEmail) {}

    protected record Patient(UUID id, String token, String email, String nationalId) {}

    protected String superToken() throws Exception {
        return loginToken(SUPER_ADMIN_EMAIL, SUPER_ADMIN_PASSWORD);
    }

    /** An approved facility in this LGA with an activated admin, doctor and lab technician. */
    protected Facility createFacility(UUID lgaId) throws Exception {
        String adminEmail = unique("admin") + "@fixture.test";
        String application = postJson("/api/v1/facilities/apply", null, """
                {"facilityName":"%s","addressLine":"1 Test Road","lgaId":"%s","licenseNumber":"%s",
                 "adminFullName":"Ada Admin","adminEmail":"%s","adminPhone":"08011111111"}
                """.formatted(unique("Fixture Hospital"), lgaId, unique("LIC"), adminEmail), 201);
        UUID facilityId = uuid(application, "$.id");
        patchJson("/api/v1/admin/facilities/" + facilityId + "/approve", superToken(), null, 204);

        activateInvited(adminEmail);
        String adminToken = loginToken(adminEmail, PASSWORD);

        String doctorEmail = unique("doctor") + "@fixture.test";
        String labEmail = unique("lab") + "@fixture.test";
        postJson("/api/v1/users/staff", adminToken, """
                {"email":"%s","fullName":"Dan Doctor","phoneNumber":"08022222222","role":"DOCTOR"}
                """.formatted(doctorEmail), 201);
        postJson("/api/v1/users/staff", adminToken, """
                {"email":"%s","fullName":"Lola Lab","phoneNumber":"08033333333","role":"LAB_TECHNICIAN"}
                """.formatted(labEmail), 201);
        activateInvited(doctorEmail);
        activateInvited(labEmail);
        return new Facility(facilityId, adminEmail, adminToken,
                loginToken(doctorEmail, PASSWORD), loginToken(labEmail, PASSWORD),
                loginUserId(doctorEmail, PASSWORD), doctorEmail);
    }

    /** A verified patient with a completed profile. */
    protected Patient createPatient() throws Exception {
        String email = unique("patient") + "@fixture.test";
        postJson("/api/v1/auth/register", null, """
                {"fullName":"Paula Patient","email":"%s","rawPassword":"%s","phoneNumber":"08044444444"}
                """.formatted(email, PASSWORD), 200);
        String otp = eventually(() -> mail.latestCode(email), "registration code for " + email);
        postJson("/api/v1/auth/verify-otp", null, "{\"email\":\"" + email + "\",\"otp\":\"" + otp + "\"}", 200);
        String token = loginToken(email, PASSWORD);
        String nationalId = unique("NIN");
        postJson("/api/v1/patients/complete-profile", token, """
                {"nationalId":"%s","dateOfBirth":"1990-05-20","gender":"FEMALE","address":"5 Patient Street"}
                """.formatted(nationalId), 200);
        return new Patient(loginUserId(email, PASSWORD), token, email, nationalId);
    }

    /** The doctor asks for access and the patient approves. Returns the grant id. */
    protected UUID grantAccess(Facility facility, Patient patient) throws Exception {
        String grant = postJson("/api/v1/access-grants", facility.doctorToken(),
                "{\"patientId\":\"" + patient.id() + "\"}", 201);
        UUID grantId = uuid(grant, "$.grantId");
        patchJson("/api/v1/access-grants/" + grantId + "/approve", patient.token(), null, 204);
        return grantId;
    }

    /** Enters a lab-initiated result and, if asked, completes it. Returns the result id. */
    protected UUID enterResult(String labToken, UUID patientId, String testType, boolean positive, boolean complete)
            throws Exception {
        String other = "OTHER".equals(testType) ? ",\"otherTestName\":\"Rare Panel\"" : "";
        String body = postJson("/api/v1/lab/results", labToken, """
                {"patientId":"%s","testType":"%s","resultValue":"result","positive":%s%s}
                """.formatted(patientId, testType, positive, other), 201);
        UUID resultId = uuid(body, "$.id");
        if (complete) {
            patchJson("/api/v1/lab/results/" + resultId + "/complete", labToken, null, 200);
        }
        return resultId;
    }

    /** The alerts this user can see for one condition. */
    @SuppressWarnings("unchecked")
    protected java.util.List<java.util.Map<String, Object>> alertsFor(String token, String condition) {
        try {
            String body = getJson("/api/v1/outbreak/alerts", token, 200);
            return JsonPath.read(body, "$[?(@.condition=='" + condition + "')]");
        } catch (Exception e) {
            return java.util.List.of();
        }
    }

    /** Gives background detection time to finish before checking that nothing was raised. */
    protected static void settle() throws InterruptedException {
        Thread.sleep(2000);
    }
}
