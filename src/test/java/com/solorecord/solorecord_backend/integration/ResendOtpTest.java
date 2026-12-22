package com.solorecord.solorecord_backend.integration;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** A patient whose sign-up code expired or never arrived can ask for a new one. */
class ResendOtpTest extends IntegrationTestBase {

    private static final String AUTH = "/api/v1/auth";

    private String registerBody(String email) {
        return "{\"fullName\":\"Resend Person\",\"email\":\"" + email + "\",\"rawPassword\":\"" + PASSWORD
                + "\",\"phoneNumber\":\"08077777777\"}";
    }

    private String emailBody(String email) {
        return "{\"email\":\"" + email + "\"}";
    }

    private String verifyBody(String email, String otp) {
        return "{\"email\":\"" + email + "\",\"otp\":\"" + otp + "\"}";
    }

    private int codesSentTo(String email) {
        return (int) mail.sentTo(email).stream().filter(m -> m.body().contains("verification code")).count();
    }

    @Test
    void anUnverifiedPatientGetsANewCodeAndTheOldOneStopsWorking() throws Exception {
        String email = unique("resend") + "@identity.test";
        postJson(AUTH + "/register", null, registerBody(email), 200);
        String first = eventually(() -> mail.latestCode(email), "the first code");

        postJson(AUTH + "/resend-otp", null, emailBody(email), 200);
        eventually(() -> codesSentTo(email) == 2 ? true : null, "the second code");
        String second = mail.latestCode(email);

        if (!first.equals(second)) {
            postJson(AUTH + "/verify-otp", null, verifyBody(email, first), 401);
        }
        postJson(AUTH + "/verify-otp", null, verifyBody(email, second), 200);
        postJson(AUTH + "/login", null,
                "{\"email\":\"" + email + "\",\"password\":\"" + PASSWORD + "\"}", 200);
    }

    @Test
    void accountsThatAreNotWaitingForVerificationGetNothingAndAnswerTheSame() throws Exception {
        // already verified patient
        Patient verified = createPatient();
        int before = codesSentTo(verified.email());
        String known = postJson(AUTH + "/resend-otp", null, emailBody(verified.email()), 200);

        // unknown email, and a staff account
        String unknown = postJson(AUTH + "/resend-otp", null, emailBody(unique("ghost") + "@identity.test"), 200);
        Facility facility = createFacility(lga(24, 2));
        int doctorBefore = codesSentTo(facility.doctorEmail()); // setup already sent the invited doctor an activation code
        postJson(AUTH + "/resend-otp", null, emailBody(facility.doctorEmail()), 200);
        postJson(AUTH + "/resend-otp", null, emailBody(SUPER_ADMIN_EMAIL), 200);

        settle();
        assertEquals(before, codesSentTo(verified.email()), "a verified account gets no new code");
        assertEquals(doctorBefore, codesSentTo(facility.doctorEmail()), "a staff account gets no sign-up code");
        assertEquals(str(known, "$.message"), str(unknown, "$.message"), "the answer must not reveal who is registered");
    }

    @Test
    void badInputIsRejectedAndRequestsAreRateLimited() throws Exception {
        postJson(AUTH + "/resend-otp", null, "{\"email\":\"not-an-email\"}", 400);
        postJson(AUTH + "/resend-otp", null, "{}", 400);
        postJson(AUTH + "/resend-otp", null, "{not json", 400);

        String email = unique("limit") + "@identity.test";
        for (int i = 0; i < 10; i++) {
            postJson(AUTH + "/resend-otp", null, emailBody(email), 200);
        }
        postJson(AUTH + "/resend-otp", null, emailBody(email), 429);
    }
}
