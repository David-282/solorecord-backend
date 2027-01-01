package com.solorecord.solorecord_backend.lab.service;

import com.solorecord.solorecord_backend.facility.service.FacilityService;
import com.solorecord.solorecord_backend.events.model.AccessAttemptDeniedEvent;
import com.solorecord.solorecord_backend.events.model.LabOrderCreatedEvent;
import com.solorecord.solorecord_backend.events.model.RecordViewedEvent;
import com.solorecord.solorecord_backend.events.model.TestResultAssignedEvent;
import com.solorecord.solorecord_backend.events.model.TestResultReviewedEvent;
import com.solorecord.solorecord_backend.events.model.TestResultEnteredEvent;
import com.solorecord.solorecord_backend.events.model.TestResultCompletedEvent;
import com.solorecord.solorecord_backend.events.publisher.EventPublisher;
import com.solorecord.solorecord_backend.identity.data.model.AccountStatus;
import com.solorecord.solorecord_backend.identity.service.UserService;
import com.solorecord.solorecord_backend.lab.data.model.OrderStatus;
import com.solorecord.solorecord_backend.lab.data.model.ResultStatus;
import com.solorecord.solorecord_backend.lab.data.model.ReviewFilter;
import com.solorecord.solorecord_backend.lab.data.model.TestOrder;
import com.solorecord.solorecord_backend.lab.data.model.TestResult;
import com.solorecord.solorecord_backend.lab.data.model.TestType;
import com.solorecord.solorecord_backend.lab.data.repository.TestOrderRepository;
import com.solorecord.solorecord_backend.lab.data.repository.TestResultRepository;
import com.solorecord.solorecord_backend.lab.dto.request.LabInitiatedResultRequest;
import com.solorecord.solorecord_backend.lab.dto.request.ResultValueRequest;
import com.solorecord.solorecord_backend.lab.dto.request.TestOrderRequest;
import com.solorecord.solorecord_backend.lab.dto.response.TestOrderResponse;
import com.solorecord.solorecord_backend.lab.dto.response.TestResultResponse;
import com.solorecord.solorecord_backend.lab.exception.InvalidLabStateException;
import com.solorecord.solorecord_backend.lab.exception.InvalidReviewerException;
import com.solorecord.solorecord_backend.lab.exception.InvalidTestTypeException;
import com.solorecord.solorecord_backend.lab.exception.LabAccessDeniedException;
import com.solorecord.solorecord_backend.lab.exception.OrderNotFoundException;
import com.solorecord.solorecord_backend.lab.exception.PatientNotFoundException;
import com.solorecord.solorecord_backend.lab.exception.ResultNotFoundException;
import com.solorecord.solorecord_backend.patient.service.AccessGrantService;
import com.solorecord.solorecord_backend.patient.service.PatientService;
import com.solorecord.solorecord_backend.patient.utility.NameMasker;
import lombok.AllArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
@AllArgsConstructor
public class LabServiceImpl implements LabService {

    private final TestOrderRepository orderRepository;
    private final TestResultRepository resultRepository;
    private final AccessGrantService accessGrantService;
    private final PatientService patientService;
    private final UserService userService;
    private final EventPublisher eventPublisher;
    private final FacilityService facilityService;

    @Override
    @Transactional
    public TestOrderResponse createOrder(UUID doctorId, UUID facilityId, TestOrderRequest request) {
        if (!accessGrantService.hasActiveAccess(doctorId, facilityId, request.patientId())) {
            eventPublisher.publish(AccessAttemptDeniedEvent.of(doctorId, request.patientId(), facilityId, "order a lab test"));
            throw new LabAccessDeniedException("You do not have active access to this patient's record");
        }

        String otherName = resolveOtherName(request.testType(), request.otherTestName());

        TestOrder saved = orderRepository.save(new TestOrder(
                request.patientId(), doctorId, facilityId, request.testType(), otherName, request.notes()));
        eventPublisher.publish(LabOrderCreatedEvent.of(saved.getId(), saved.getPatientId(), doctorId, facilityId));
        return toResponse(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TestOrderResponse> listPendingOrders(UUID facilityId) {
        return toOrderResponses(orderRepository.findTop200ByFacilityIdAndStatusOrderByOrderedAtAsc(facilityId, OrderStatus.PENDING));
    }

    @Override
    @Transactional(readOnly = true)
    public List<TestResultResponse> listResultsForLabTech(UUID labTechId, ResultStatus status) {
        List<TestResult> found = status == null
                ? resultRepository.findTop200ByLabTechIdOrderByEnteredAtDesc(labTechId)
                : resultRepository.findTop200ByLabTechIdAndStatusOrderByEnteredAtDesc(labTechId, status);
        return toResultResponses(found);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TestResultResponse> listUnroutedResults(UUID facilityId) {
        return toResultResponses(resultRepository
                .findByFacilityIdAndStatusAndTestOrderIdIsNullAndReviewingDoctorIdIsNullOrderByCompletedAtDesc(
                        facilityId, ResultStatus.COMPLETED));
    }

    @Override
    @Transactional
    public TestResultResponse enterOrderResult(UUID labTechId, UUID facilityId, UUID orderId, ResultValueRequest request) {
        // Another facility's order is "not found", the same as an order that doesn't exist.
        TestOrder order = orderRepository.findByIdAndFacilityId(orderId, facilityId)
                .orElseThrow(() -> new OrderNotFoundException("Order not found"));

        if (order.getStatus() != OrderStatus.PENDING || resultRepository.existsByTestOrderId(orderId)) {
            throw new InvalidLabStateException("A result has already been entered for this order");
        }

        TestResult saved = resultRepository.save(new TestResult(
                order.getPatientId(), labTechId, facilityId, order.getId(),
                order.getTestType(), order.getOtherTestName(),
                request.resultValue().strip(), request.positive(), order.getDoctorId()));
        eventPublisher.publish(TestResultEnteredEvent.of(saved.getId(), saved.getPatientId(), labTechId, facilityId, orderId));
        return toResponse(saved);
    }

    @Override
    @Transactional
    public TestResultResponse enterLabInitiatedResult(UUID labTechId, UUID facilityId, LabInitiatedResultRequest request) {
        if (!patientService.hasCompletedProfile(request.patientId())) {
            throw new PatientNotFoundException("Patient not found");
        }

        String otherName = resolveOtherName(request.testType(), request.otherTestName());

        TestResult saved = resultRepository.save(new TestResult(
                request.patientId(), labTechId, facilityId, null,
                request.testType(), otherName, request.resultValue().strip(), request.positive(), null));
        eventPublisher.publish(TestResultEnteredEvent.of(saved.getId(), saved.getPatientId(), labTechId, facilityId, null));
        return toResponse(saved);
    }

    @Override
    @Transactional
    public TestResultResponse updateResultValue(UUID labTechId, UUID facilityId, UUID resultId, ResultValueRequest request) {
        TestResult result = loadOwnResult(labTechId, facilityId, resultId);
        if (result.isCompleted()) {
            throw new InvalidLabStateException("A completed result cannot be changed");
        }
        result.updateResult(request.resultValue().strip(), request.positive());
        return toResponse(result);
    }

    @Override
    @Transactional
    public TestResultResponse completeResult(UUID labTechId, UUID facilityId, UUID resultId) {
        TestResult result = loadOwnResult(labTechId, facilityId, resultId);
        if (result.isCompleted()) {
            throw new InvalidLabStateException("This result is already completed");
        }

        if (result.getPositive() == null) {
            throw new InvalidLabStateException("Set whether the result is positive before completing it");
        }

        result.markCompleted();

        if (result.getTestOrderId() != null) {
            orderRepository.findById(result.getTestOrderId()).ifPresent(TestOrder::fulfil);
        }

        eventPublisher.publish(TestResultCompletedEvent.of(
                result.getId(), result.getPatientId(), result.getFacilityId(),
                result.getTestType().name(), result.getReviewingDoctorId(), labTechId, result.getPositive()));
        return toResponse(result);
    }

    @Override
    @Transactional
    public TestResultResponse routeResult(UUID adminId, UUID adminFacilityId, UUID resultId, UUID doctorId) {
        TestResult result = resultRepository.findByIdAndFacilityId(resultId, adminFacilityId)
                .orElseThrow(() -> new ResultNotFoundException("Result not found"));

        if (result.getTestOrderId() != null) {
            throw new InvalidLabStateException("Only lab-initiated results can be routed; this one has an ordering doctor");
        }
        if (!result.isCompleted()) {
            throw new InvalidLabStateException("Only completed results can be routed");
        }

        boolean validDoctor = userService.getUserByFacilityId(adminFacilityId).stream()
                .anyMatch(u -> doctorId.equals(u.getId())
                        && "DOCTOR".equals(u.getRole())
                        && u.getStatus() == AccountStatus.ACTIVE);
        if (!validDoctor) {
            throw new InvalidReviewerException("Reviewer must be an active doctor at your facility");
        }

        result.routeTo(doctorId);
        eventPublisher.publish(TestResultAssignedEvent.of(result.getId(), doctorId, adminFacilityId, adminId));
        return toResponse(result);
    }

    // Not read-only: the view is written to the audit trail in this transaction.
    @Override
    @Transactional
    public List<TestResultResponse> getResultsForDoctor(UUID doctorId, UUID facilityId, UUID patientId) {
        if (!accessGrantService.hasActiveAccess(doctorId, facilityId, patientId)) {
            eventPublisher.publish(AccessAttemptDeniedEvent.of(doctorId, patientId, facilityId, "view lab results"));
            throw new LabAccessDeniedException("You do not have active access to this patient's record");
        }
        eventPublisher.publish(RecordViewedEvent.of(doctorId, patientId, facilityId, "LAB_RESULTS"));
        return completedResults(patientId);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TestResultResponse> getOwnResults(UUID patientId) {
        return completedResults(patientId);
    }

    // Not read-only: each patient whose results are shown is written to the audit trail, as in getResultsForDoctor.
    @Override
    @Transactional
    public List<TestResultResponse> listAssignedResults(UUID doctorId, UUID facilityId, ReviewFilter filter) {
        List<TestResult> found;
        if (filter == ReviewFilter.UNREVIEWED) {
            found = resultRepository.findTop200ByReviewingDoctorIdAndStatusAndReviewedAtIsNullOrderByCompletedAtDesc(
                    doctorId, ResultStatus.COMPLETED);
        } else if (filter == ReviewFilter.REVIEWED) {
            found = resultRepository.findTop200ByReviewingDoctorIdAndStatusAndReviewedAtIsNotNullOrderByCompletedAtDesc(
                    doctorId, ResultStatus.COMPLETED);
        } else {
            found = resultRepository.findTop200ByReviewingDoctorIdAndStatusOrderByCompletedAtDesc(
                    doctorId, ResultStatus.COMPLETED);
        }
        // Consent is checked once per patient, not once per result.
        Map<UUID, Boolean> access = new HashMap<>();
        List<TestResult> visible = found.stream()
                .filter(r -> access.computeIfAbsent(r.getPatientId(),
                        pid -> accessGrantService.hasActiveAccess(doctorId, facilityId, pid)))
                .toList();
        visible.stream().map(TestResult::getPatientId).distinct()
                .forEach(pid -> eventPublisher.publish(RecordViewedEvent.of(doctorId, pid, facilityId, "LAB_RESULTS")));
        return toResultResponses(visible);
    }

    @Override
    @Transactional
    public TestResultResponse markReviewed(UUID doctorId, UUID facilityId, UUID resultId) {
        // Someone else's result is "not found", the same as one that doesn't exist.
        TestResult result = resultRepository.findByIdAndReviewingDoctorId(resultId, doctorId)
                .orElseThrow(() -> new ResultNotFoundException("Result not found"));
        if (!result.isCompleted()) {
            throw new InvalidLabStateException("Only completed results can be marked as reviewed");
        }
        if (!accessGrantService.hasActiveAccess(doctorId, facilityId, result.getPatientId())) {
            eventPublisher.publish(AccessAttemptDeniedEvent.of(doctorId, result.getPatientId(), facilityId, "review a lab result"));
            throw new LabAccessDeniedException("You do not have active access to this patient's record");
        }
        if (!result.isReviewed()) {
            result.markReviewed();
            eventPublisher.publish(TestResultReviewedEvent.of(result.getId(), result.getPatientId(), doctorId, facilityId));
        }
        return toResponse(result);
    }

    @Override
    @Transactional(readOnly = true)
    public List<TestOrderResponse> listOrdersForDoctor(UUID doctorId, UUID facilityId, OrderStatus status) {
        List<TestOrder> orders = status == null
                ? orderRepository.findTop200ByDoctorIdOrderByOrderedAtDesc(doctorId)
                : orderRepository.findTop200ByDoctorIdAndStatusOrderByOrderedAtDesc(doctorId, status);
        Map<UUID, Boolean> access = new HashMap<>();
        List<TestOrderResponse> responses = toOrderResponses(orders);
        return responses.stream().map(o -> access.computeIfAbsent(o.patientId(),
                        pid -> accessGrantService.hasActiveAccess(doctorId, facilityId, pid))
                ? o
                : new TestOrderResponse(o.id(), o.patientId(), o.doctorId(), o.facilityId(), o.testType(),
                        o.otherTestName(), o.notes(), o.status(), o.orderedAt(),
                        NameMasker.mask(o.patientName()), o.doctorName(), o.facilityName()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public long countPositiveCompletedResults(TestType testType, Collection<UUID> facilityIds, LocalDateTime since) {
        if (facilityIds == null || facilityIds.isEmpty()) {
            return 0;
        }
        return resultRepository.countByTestTypeAndStatusAndPositiveTrueAndCompletedAtGreaterThanEqualAndFacilityIdIn(
                testType, ResultStatus.COMPLETED, since, facilityIds);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isCompletedResultForPatient(UUID resultId, UUID patientId) {
        return resultRepository.existsByIdAndPatientIdAndStatus(resultId, patientId, ResultStatus.COMPLETED);
    }

    private List<TestResultResponse> completedResults(UUID patientId) {
        return toResultResponses(resultRepository.findByPatientIdAndStatusOrderByCompletedAtDesc(patientId, ResultStatus.COMPLETED));
    }

    /** Only the technician who entered a result can change or complete it. */
    private TestResult loadOwnResult(UUID labTechId, UUID facilityId, UUID resultId) {
        return resultRepository.findByIdAndFacilityId(resultId, facilityId)
                .filter(r -> r.getLabTechId().equals(labTechId))
                .orElseThrow(() -> new ResultNotFoundException("Result not found"));
    }

    /** OTHER needs a name, which is trimmed and lower-cased; every other type must not carry one. */
    private String resolveOtherName(TestType type, String otherTestName) {
        if (type != TestType.OTHER) {
            return null;
        }
        if (otherTestName == null || otherTestName.isBlank()) {
            throw new InvalidTestTypeException("otherTestName is required when testType is OTHER");
        }
        return otherTestName.strip().toLowerCase();
    }

    private TestOrderResponse toResponse(TestOrder o) {
        return toOrderResponses(List.of(o)).get(0);
    }

    private TestResultResponse toResponse(TestResult r) {
        return toResultResponses(List.of(r)).get(0);
    }

    /** Names for a whole list come from one lookup, not one per row. */
    private List<TestOrderResponse> toOrderResponses(List<TestOrder> orders) {
        Set<UUID> userIds = new HashSet<>();
        Set<UUID> facilityIds = new HashSet<>();
        orders.forEach(o -> {
            userIds.add(o.getPatientId());
            userIds.add(o.getDoctorId());
            facilityIds.add(o.getFacilityId());
        });
        Map<UUID, String> users = userService.getFullNames(userIds);
        Map<UUID, String> facilities = facilityService.getFacilityNames(facilityIds);
        return orders.stream().map(o -> new TestOrderResponse(
                o.getId(), o.getPatientId(), o.getDoctorId(), o.getFacilityId(),
                o.getTestType(), o.getOtherTestName(), o.getNotes(), o.getStatus(), o.getOrderedAt(),
                users.get(o.getPatientId()), users.get(o.getDoctorId()), facilities.get(o.getFacilityId()))).toList();
    }

    private List<TestResultResponse> toResultResponses(List<TestResult> results) {
        Set<UUID> userIds = new HashSet<>();
        Set<UUID> facilityIds = new HashSet<>();
        results.forEach(r -> {
            userIds.add(r.getPatientId());
            userIds.add(r.getLabTechId());
            if (r.getReviewingDoctorId() != null) {
                userIds.add(r.getReviewingDoctorId());
            }
            facilityIds.add(r.getFacilityId());
        });
        Map<UUID, String> users = userService.getFullNames(userIds);
        Map<UUID, String> facilities = facilityService.getFacilityNames(facilityIds);
        return results.stream().map(r -> new TestResultResponse(
                r.getId(), r.getPatientId(), r.getLabTechId(), r.getFacilityId(),
                r.getTestOrderId(), r.getTestType(), r.getOtherTestName(), r.getResultValue(), r.getPositive(), r.getStatus(),
                r.getEnteredAt(), r.getCompletedAt(), r.getReviewingDoctorId(), r.getReviewedAt(),
                users.get(r.getPatientId()), users.get(r.getLabTechId()),
                r.getReviewingDoctorId() == null ? null : users.get(r.getReviewingDoctorId()),
                facilities.get(r.getFacilityId()))).toList();
    }
}
