package com.solorecord.solorecord_backend.integration;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** A technician's own results, so a draft that was never completed can be found again. */
class LabTechResultsTest extends IntegrationTestBase {

    private static final String MINE = "/api/v1/lab/results/mine";

    @Test
    void technicianSeesOwnDraftsAndCompletedResultsOnly() throws Exception {
        Facility facility = createFacility(lga(15, 1));
        Facility other = createFacility(lga(15, 2));
        Patient patient = createPatient();

        UUID draft = enterResult(facility.labToken(), patient.id(), "MALARIA", true, false);
        UUID done = enterResult(facility.labToken(), patient.id(), "TYPHOID", false, true);
        enterResult(other.labToken(), patient.id(), "MALARIA", false, true);

        // both, newest first
        String all = getJson(MINE, facility.labToken(), 200);
        assertEquals(2, count(all, "$"));
        assertEquals(done, uuid(all, "$[0].id"));
        assertEquals(draft, uuid(all, "$[1].id"));

        // drafts can still be completed after they are found again
        String drafts = getJson(MINE + "?status=PENDING", facility.labToken(), 200);
        assertEquals(1, count(drafts, "$"));
        assertEquals(draft, uuid(drafts, "$[0].id"));
        assertEquals("PENDING", str(drafts, "$[0].status"));
        patchJson("/api/v1/lab/results/" + draft + "/complete", facility.labToken(), null, 200);

        assertEquals(0, count(getJson(MINE + "?status=PENDING", facility.labToken(), 200), "$"));
        assertEquals(2, count(getJson(MINE + "?status=COMPLETED", facility.labToken(), 200), "$"));

        // another facility's technician sees only their own
        assertEquals(1, count(getJson(MINE, other.labToken(), 200), "$"));
    }

    @Test
    void onlyTechniciansCanListAndBadStatusIsRejected() throws Exception {
        Facility facility = createFacility(lga(15, 3));

        getJson(MINE, facility.doctorToken(), 403);
        getJson(MINE, facility.adminToken(), 403);
        getJson(MINE, null, 401);
        getJson(MINE + "?status=nonsense", facility.labToken(), 400);
    }

    @Test
    void orderDraftIsFoundByItsOrderId() throws Exception {
        Facility facility = createFacility(lga(15, 4));
        Patient patient = createPatient();
        grantAccess(facility, patient);

        String order = postJson("/api/v1/lab/orders", facility.doctorToken(),
                "{\"patientId\":\"" + patient.id() + "\",\"testType\":\"MALARIA\"}", 201);
        UUID orderId = uuid(order, "$.id");
        postJson("/api/v1/lab/orders/" + orderId + "/results", facility.labToken(),
                "{\"resultValue\":\"seen\",\"positive\":true}", 201);

        // the order is still in the queue, and its draft points back at it
        assertEquals(1, count(getJson("/api/v1/lab/orders/pending", facility.labToken(), 200), "$"));
        String drafts = getJson(MINE + "?status=PENDING", facility.labToken(), 200);
        assertEquals(orderId, uuid(drafts, "$[0].testOrderId"));
        // entering a second result for the same order is refused
        postJson("/api/v1/lab/orders/" + orderId + "/results", facility.labToken(),
                "{\"resultValue\":\"again\",\"positive\":true}", 409);
    }
}
