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
        String states = getJson("/api/v1/location/states", null, 200);
        String stateId = str(states, "$[0].stateId");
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
}
