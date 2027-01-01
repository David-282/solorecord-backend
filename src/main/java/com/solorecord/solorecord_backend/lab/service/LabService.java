package com.solorecord.solorecord_backend.lab.service;

import com.solorecord.solorecord_backend.lab.data.model.OrderStatus;
import com.solorecord.solorecord_backend.lab.data.model.ResultStatus;
import com.solorecord.solorecord_backend.lab.data.model.ReviewFilter;
import com.solorecord.solorecord_backend.lab.data.model.TestType;
import com.solorecord.solorecord_backend.lab.dto.request.LabInitiatedResultRequest;
import com.solorecord.solorecord_backend.lab.dto.request.ResultValueRequest;
import com.solorecord.solorecord_backend.lab.dto.request.TestOrderRequest;
import com.solorecord.solorecord_backend.lab.dto.response.TestOrderResponse;
import com.solorecord.solorecord_backend.lab.dto.response.TestResultResponse;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Doctor, lab tech, admin and facility always come from the authenticated principal.
 * Orders need the doctor's active access grant. Lab-initiated walk-in results need no grant
 * but are limited to the lab tech's own facility.
 */
public interface LabService {

    TestOrderResponse createOrder(UUID doctorId, UUID facilityId, TestOrderRequest request);

    List<TestOrderResponse> listPendingOrders(UUID facilityId);

    /**
     * The results this technician entered, newest first. PENDING ones are drafts that can still be edited
     * and completed. A null status returns both.
     */
    List<TestResultResponse> listResultsForLabTech(UUID labTechId, ResultStatus status);

    /** Completed walk-in results at this facility still waiting for the admin to route them to a doctor. */
    List<TestResultResponse> listUnroutedResults(UUID facilityId);

    TestResultResponse enterOrderResult(UUID labTechId, UUID facilityId, UUID orderId, ResultValueRequest request);

    TestResultResponse enterLabInitiatedResult(UUID labTechId, UUID facilityId, LabInitiatedResultRequest request);

    TestResultResponse updateResultValue(UUID labTechId, UUID facilityId, UUID resultId, ResultValueRequest request);

    TestResultResponse completeResult(UUID labTechId, UUID facilityId, UUID resultId);

    TestResultResponse routeResult(UUID adminId, UUID adminFacilityId, UUID resultId, UUID doctorId);

    List<TestResultResponse> getResultsForDoctor(UUID doctorId, UUID facilityId, UUID patientId);

    List<TestResultResponse> getOwnResults(UUID patientId);

    /**
     * Completed results routed to this doctor, newest first, limited to patients the doctor still has
     * active access to. A null filter returns both reviewed and unreviewed.
     */
    List<TestResultResponse> listAssignedResults(UUID doctorId, UUID facilityId, ReviewFilter filter);

    /** Only the reviewing doctor can do this, and only with active access. Repeating it keeps the first time. */
    TestResultResponse markReviewed(UUID doctorId, UUID facilityId, UUID resultId);

    /** Orders this doctor placed, newest first. Patient names are masked once access is gone. */
    List<TestOrderResponse> listOrdersForDoctor(UUID doctorId, UUID facilityId, OrderStatus status);

    /** Aggregate only, for outbreak detection: completed positive results of a type since a time. */
    long countPositiveCompletedResults(TestType testType, Collection<UUID> facilityIds, LocalDateTime since);

    /** Used by clinical to validate a diagnosis link. */
    boolean isCompletedResultForPatient(UUID resultId, UUID patientId);
}
