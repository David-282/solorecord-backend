package com.solorecord.solorecord_backend.integration;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Facility applications and their review by the super admin. */
class FacilityTest extends IntegrationTestBase {

    private static final String APPLY = "/api/v1/facilities/apply";
    private static final String ADMIN = "/api/v1/admin/facilities";

    private String application(String license, String adminEmail, Object lgaId) {
        return """
                {"facilityName":"%s","addressLine":"1 Road","lgaId":"%s","licenseNumber":"%s",
                 "adminFullName":"Ada Admin","adminEmail":"%s","adminPhone":"08011111111"}
                """.formatted(unique("Hospital"), lgaId, license, adminEmail);
    }

    @Test
    void locationsArePublic() throws Exception {
        String states = getJson("/api/v1/location/states", null, 200);
        assertEquals(37, count(states, "$"));
        String lgas = getJson("/api/v1/location/states/" + str(states, "$[0].stateId") + "/lgas", null, 200);
        assertTrue(count(lgas, "$") > 0);
    }

    @Test
    void applicationIsValidatedAndShownToTheSuperAdminOnly() throws Exception {
        UUID lgaId = lga(20, 0);
        String license = unique("LIC");
        String adminEmail = unique("apply") + "@facility.test";

        postJson(APPLY, null, application(license, "not-an-email", lgaId), 400);
        postJson(APPLY, null, application("", adminEmail, lgaId), 400);
        postJson(APPLY, null, application(license, adminEmail, UUID.randomUUID()), 400); // no such LGA

        String created = postJson(APPLY, null, application(license, adminEmail, lgaId), 201);
        UUID id = uuid(created, "$.id");

        // the same licence cannot be filed again while it is waiting, however it is typed
        postJson(APPLY, null, application(license, adminEmail, lgaId), 409);
        postJson(APPLY, null, application("  " + license.toUpperCase() + " ", adminEmail, lgaId), 409);

        // the review queue is for the super admin
        String pending = getJson(ADMIN + "/pending", superToken(), 200);
        assertTrue(pending.contains(id.toString()));
        assertEquals(lgaId.toString(), firstOf(pending, "$[?(@.id=='" + id + "')].lgaId"));
        // everything the super admin needs to verify the application is in the queue
        String entry = "$[?(@.id=='" + id + "')]";
        assertEquals("1 Road", firstOf(pending, entry + ".addressLine"));
        assertEquals("Ada Admin", firstOf(pending, entry + ".adminFullName"));
        assertEquals("08011111111", firstOf(pending, entry + ".adminPhone"));
        assertFalse(firstOf(pending, entry + ".lgaName").isBlank());
        assertFalse(firstOf(pending, entry + ".stateName").isBlank());
        Facility existing = createFacility(lga(21, 0));
        getJson(ADMIN + "/pending", existing.adminToken(), 403);
        getJson(ADMIN + "/pending", existing.doctorToken(), 403);
        getJson(ADMIN + "/pending", null, 401);
        patchJson(ADMIN + "/" + id + "/approve", existing.adminToken(), null, 403);
    }

    @Test
    void approvalCreatesTheAdminAndBlocksReapplication() throws Exception {
        UUID lgaId = lga(22, 0);
        String license = unique("LIC");
        String adminEmail = unique("approve") + "@facility.test";
        UUID id = uuid(postJson(APPLY, null, application(license, adminEmail, lgaId), 201), "$.id");

        patchJson(ADMIN + "/" + id + "/approve", superToken(), null, 204);
        assertFalse(getJson(ADMIN + "/pending", superToken(), 200).contains(id.toString()));

        // the facility admin account exists and can be activated
        activateInvited(adminEmail);
        assertEquals("FACILITY_ADMIN", str(postJson("/api/v1/auth/login", null,
                "{\"email\":\"" + adminEmail + "\",\"password\":\"" + PASSWORD + "\"}", 200), "$.role"));

        // an approved licence cannot be filed again, and a review is final
        postJson(APPLY, null, application(license, unique("other") + "@facility.test", lgaId), 409);
        patchJson(ADMIN + "/" + id + "/approve", superToken(), null, 409);
        patchJson(ADMIN + "/" + id + "/reject", superToken(), "{\"rejectionMessage\":\"Too late\"}", 409);
        patchJson(ADMIN + "/" + UUID.randomUUID() + "/approve", superToken(), null, 404);
    }

    @Test
    void rejectionNeedsAReasonAndLetsTheFacilityReapply() throws Exception {
        UUID lgaId = lga(23, 0);
        String license = unique("LIC");
        String adminEmail = unique("reject") + "@facility.test";
        UUID id = uuid(postJson(APPLY, null, application(license, adminEmail, lgaId), 201), "$.id");

        patchJson(ADMIN + "/" + id + "/reject", superToken(), "{\"rejectionMessage\":\"\"}", 400);
        patchJson(ADMIN + "/" + id + "/reject", superToken(), "{\"rejectionMessage\":\"Licence could not be verified\"}", 204);
        assertFalse(getJson(ADMIN + "/pending", superToken(), 200).contains(id.toString()));

        // a rejected application does not block a corrected one
        postJson(APPLY, null, application(license, adminEmail, lgaId), 201);
    }

    @Test
    void aRejectedApplicationCannotBeReviewedAgain() throws Exception {
        UUID lgaId = lga(24, 0);
        UUID id = uuid(postJson(APPLY, null,
                application(unique("LIC"), unique("again") + "@facility.test", lgaId), 201), "$.id");
        patchJson(ADMIN + "/" + id + "/reject", superToken(), "{\"rejectionMessage\":\"No licence on file\"}", 204);

        patchJson(ADMIN + "/" + id + "/reject", superToken(), "{\"rejectionMessage\":\"Again\"}", 409);
        patchJson(ADMIN + "/" + id + "/approve", superToken(), null, 409);
    }

    @Test
    void approvalFailsCleanlyWhenTheAdminEmailIsAlreadyAnAccount() throws Exception {
        Patient existing = createPatient();
        UUID id = uuid(postJson(APPLY, null,
                application(unique("LIC"), existing.email(), lga(25, 0)), 201), "$.id");

        patchJson(ADMIN + "/" + id + "/approve", superToken(), null, 409);
        // nothing was half-done: the application is still waiting for a decision
        assertTrue(getJson(ADMIN + "/pending", superToken(), 200).contains(id.toString()));
    }
}
