package com.solorecord.solorecord_backend.integration;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** CORS, token handling and the shape of error responses. Each check is its own test so a failure stays isolated. */
class CrossCuttingTest extends IntegrationTestBase {

    @Test
    void corsAllowsTheFrontendOriginOnly() throws Exception {
        var allowed = mvc.perform(options("/api/v1/auth/login")
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "Authorization,Content-Type"))
                .andExpect(status().isOk()).andReturn();
        assertEquals("http://localhost:5173", allowed.getResponse().getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));

        var refused = mvc.perform(options("/api/v1/auth/login")
                        .header(HttpHeaders.ORIGIN, "https://evil.example")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST"))
                .andReturn();
        assertNull(refused.getResponse().getHeader(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
        assertEquals(403, refused.getResponse().getStatus());
    }

    @Test
    void protectedRoutesRejectMissingAndBadTokens() throws Exception {
        getJson("/api/v1/audit", null, 401);
        getJson("/api/v1/audit", "not-a-token", 401);
        getJson("/api/v1/users/facility", "eyJhbGciOiJIUzI1NiJ9.e30.tampered", 401);
        String valid = superToken();
        getJson("/api/v1/audit", valid.substring(0, valid.length() - 3) + "abc", 401);
    }

    @Test
    void publicRoutesNeedNoToken() throws Exception {
        getJson("/api/v1/location/states", null, 200);
    }

    @Test
    void wrongMethodAndUnknownRouteGiveCleanStatuses() throws Exception {
        patchJson("/api/v1/location/states", superToken(), null, 405);
        getJson("/api/v1/no-such-route", superToken(), 404);
    }

    @Test
    void malformedIdsAreABadRequestNotAServerError() throws Exception {
        getJson("/api/v1/outbreak/alerts/not-a-uuid", superToken(), 400);
        patchJson("/api/v1/outbreak/alerts/not-a-uuid/escalate", superToken(), null, 400);
    }

    @Test
    void malformedJsonAndMissingBodyAreABadRequest() throws Exception {
        postJson("/api/v1/auth/login", null, "{not json", 400);
        postJson("/api/v1/auth/login", null, "", 400);
    }
}
