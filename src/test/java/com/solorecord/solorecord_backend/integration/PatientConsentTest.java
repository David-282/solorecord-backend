package com.solorecord.solorecord_backend.integration;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Patient profiles, doctor lookup and the access-grant (consent) lifecycle through the real application. */
class PatientConsentTest extends IntegrationTestBase {

    private static final String GRANTS = "/api/v1/access-grants";
    private static final String PROFILE = "/api/v1/patients/complete-profile";

    private String profileBody(String nationalId, String dob, String address) {
        return "{\"nationalId\":\"" + nationalId + "\",\"dateOfBirth\":\"" + dob
                + "\",\"gender\":\"MALE\",\"address\":\"" + address + "\"}";
    }

    private String lookupBody(String nationalId, String dob) {
        return "{\"nationalId\":\"" + nationalId + "\",\"dateOfBirth\":\"" + dob + "\"}";
    }

    /** Registers and verifies a patient but stops before the profile is completed. Returns the token. */
    private String registerWithoutProfile(String email) throws Exception {
        postJson("/api/v1/auth/register", null, """
                {"fullName":"New Patient","email":"%s","rawPassword":"%s","phoneNumber":"08055555555"}
                """.formatted(email, PASSWORD), 200);
        String otp = eventually(() -> mail.latestCode(email), "registration code for " + email);
        postJson("/api/v1/auth/verify-otp", null, "{\"email\":\"" + email + "\",\"otp\":\"" + otp + "\"}", 200);
        return loginToken(email, PASSWORD);
    }

    @Test
    void patientProfileIsCompletedOnceAndGatesTheRestOfTheApi() throws Exception {
        String email = unique("newpatient") + "@consent.test";
        String token = registerWithoutProfile(email);

        // until the profile is complete, everything but the profile endpoints is refused
        getJson("/api/v1/clinical/me/record", token, 403);
        assertTrue(getJson("/api/v1/patients/profile-status", token, 200).contains("false"));

        String nationalId = unique("NIN");
        postJson(PROFILE, token, profileBody(nationalId, "1991-03-04", ""), 400);
        postJson(PROFILE, token, profileBody(nationalId, "2999-01-01", "1 Street"), 400);
        postJson(PROFILE, token, profileBody(nationalId, "1991-03-04", "1 Street"), 200);
        assertTrue(getJson("/api/v1/patients/profile-status", token, 200).contains("true"));
        getJson("/api/v1/clinical/me/record", token, 200);

        // one profile per patient, and one patient per national ID
        postJson(PROFILE, token, profileBody(unique("NIN"), "1991-03-04", "1 Street"), 409);
        String otherToken = registerWithoutProfile(unique("second") + "@consent.test");
        postJson(PROFILE, otherToken, profileBody(nationalId, "1980-01-01", "2 Street"), 409);

        // only patients complete a profile
        Facility facility = createFacility(lga(12, 0));
        postJson(PROFILE, facility.doctorToken(), profileBody(unique("NIN"), "1991-03-04", "1 Street"), 403);
    }

    @Test
    void doctorLookupNeedsExactDetailsAndMasksTheName() throws Exception {
        Facility facility = createFacility(lga(13, 0));
        Patient patient = createPatient();

        String found = postJson("/api/v1/patients/lookup", facility.doctorToken(),
                lookupBody(patient.nationalId(), "1990-05-20"), 200);
        assertEquals(patient.id(), uuid(found, "$.patientId"));
        assertNotEquals("Paula Patient", str(found, "$.name"));
        assertFalse(found.contains("Paula Patient"), "the full name must not be returned");

        postJson("/api/v1/patients/lookup", facility.doctorToken(), lookupBody(patient.nationalId(), "1990-05-21"), 404);
        postJson("/api/v1/patients/lookup", facility.doctorToken(), lookupBody(unique("NIN"), "1990-05-20"), 404);
        postJson("/api/v1/patients/lookup", facility.doctorToken(), lookupBody(patient.nationalId(), "2999-01-01"), 400);
        postJson("/api/v1/patients/lookup", facility.doctorToken(), "{\"dateOfBirth\":\"1990-05-20\"}", 400);

        // doctors and lab technicians look patients up; nobody else can
        postJson("/api/v1/patients/lookup", facility.labToken(), lookupBody(patient.nationalId(), "1990-05-20"), 200);
        postJson("/api/v1/patients/lookup", facility.adminToken(), lookupBody(patient.nationalId(), "1990-05-20"), 403);
        postJson("/api/v1/patients/lookup", patient.token(), lookupBody(patient.nationalId(), "1990-05-20"), 403);
        postJson("/api/v1/patients/lookup", null, lookupBody(patient.nationalId(), "1990-05-20"), 401);
    }

    @Test
    void lookupIsRateLimitedPerDoctor() throws Exception {
        Facility facility = createFacility(lga(14, 0));
        Patient patient = createPatient();

        // ten attempts are allowed in the window, wrong or right
        for (int i = 0; i < 10; i++) {
            postJson("/api/v1/patients/lookup", facility.doctorToken(), lookupBody(unique("NIN"), "1990-05-20"), 404);
        }
        postJson("/api/v1/patients/lookup", facility.doctorToken(), lookupBody(patient.nationalId(), "1990-05-20"), 429);

        // the limit belongs to that doctor only
        Facility other = createFacility(lga(15, 0));
        postJson("/api/v1/patients/lookup", other.doctorToken(), lookupBody(patient.nationalId(), "1990-05-20"), 200);
    }

    @Test
    void accessGrantLifecycle() throws Exception {
        Facility facility = createFacility(lga(16, 0));
        Patient patient = createPatient();
        Patient stranger = createPatient();
        String body = "{\"patientId\":\"" + patient.id() + "\"}";

        // only doctors request, and only for patients that exist
        postJson(GRANTS, patient.token(), body, 403);
        postJson(GRANTS, facility.labToken(), body, 403);
        postJson(GRANTS, facility.doctorToken(), "{\"patientId\":\"" + UUID.randomUUID() + "\"}", 404);
        postJson(GRANTS, facility.doctorToken(), "{}", 400);

        int emailsBefore = mail.sentTo(patient.email()).size();
        String requested = postJson(GRANTS, facility.doctorToken(), body, 201);
        UUID grantId = uuid(requested, "$.grantId");
        assertEquals("PENDING", str(requested, "$.status"));
        assertEquals(facility.doctorId(), uuid(requested, "$.doctorId"));
        assertEquals(facility.id(), uuid(requested, "$.facilityId"));
        eventually(() -> mail.sentTo(patient.email()).size() > emailsBefore ? true : null, "the access request email");

        // one open request per doctor, patient and facility
        postJson(GRANTS, facility.doctorToken(), body, 409);
        assertTrue(getJson(GRANTS + "/pending", patient.token(), 200).contains(grantId.toString()));
        assertTrue(getJson(GRANTS + "/mine", facility.doctorToken(), 200).contains(grantId.toString()));
        getJson(GRANTS + "/pending", facility.doctorToken(), 403);
        getJson(GRANTS + "/mine", patient.token(), 403);

        // only the patient it concerns can answer it
        patchJson(GRANTS + "/" + grantId + "/approve", facility.doctorToken(), null, 403);
        patchJson(GRANTS + "/" + grantId + "/approve", stranger.token(), null, 404);
        patchJson(GRANTS + "/" + grantId + "/revoke", patient.token(), null, 409); // nothing to revoke yet

        patchJson(GRANTS + "/" + grantId + "/approve", patient.token(), null, 204);
        postJson(GRANTS, facility.doctorToken(), body, 409);                        // now it is active
        patchJson(GRANTS + "/" + grantId + "/approve", patient.token(), null, 409);
        patchJson(GRANTS + "/" + grantId + "/deny", patient.token(), null, 409);
        assertFalse(getJson(GRANTS + "/pending", patient.token(), 200).contains(grantId.toString()));

        patchJson(GRANTS + "/" + grantId + "/revoke", patient.token(), null, 204);
        patchJson(GRANTS + "/" + grantId + "/revoke", patient.token(), null, 409);

        // after revoking, the doctor can ask again; that is a new grant, and it can be denied
        String again = postJson(GRANTS, facility.doctorToken(), body, 201);
        UUID secondId = uuid(again, "$.grantId");
        assertNotEquals(grantId, secondId);
        patchJson(GRANTS + "/" + secondId + "/deny", patient.token(), null, 204);
        patchJson(GRANTS + "/" + secondId + "/deny", patient.token(), null, 409);
        patchJson(GRANTS + "/" + secondId + "/revoke", patient.token(), null, 409);
        patchJson(GRANTS + "/" + secondId + "/approve", patient.token(), null, 409);

        // history is kept: both grants are still listed for the doctor
        String mine = getJson(GRANTS + "/mine", facility.doctorToken(), 200);
        assertTrue(mine.contains(grantId.toString()) && mine.contains(secondId.toString()));
    }
}
