package com.solorecord.solorecord_backend.lab.data.repository;

import com.solorecord.solorecord_backend.lab.data.model.ResultStatus;
import com.solorecord.solorecord_backend.lab.data.model.TestResult;
import com.solorecord.solorecord_backend.lab.data.model.TestType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface TestResultRepository extends JpaRepository<TestResult, UUID> {

    Optional<TestResult> findByIdAndFacilityId(UUID id, UUID facilityId);

    boolean existsByTestOrderId(UUID testOrderId);

    boolean existsByIdAndPatientIdAndStatus(UUID id, UUID patientId, ResultStatus status);

    long countByTestTypeAndStatusAndPositiveTrueAndCompletedAtGreaterThanEqualAndFacilityIdIn(
            TestType testType, ResultStatus status, LocalDateTime since, Collection<UUID> facilityIds);

    List<TestResult> findByPatientIdAndStatusOrderByCompletedAtDesc(UUID patientId, ResultStatus status);

    List<TestResult> findTop200ByLabTechIdOrderByEnteredAtDesc(UUID labTechId);

    List<TestResult> findTop200ByLabTechIdAndStatusOrderByEnteredAtDesc(UUID labTechId, ResultStatus status);

    List<TestResult> findTop200ByReviewingDoctorIdAndStatusOrderByCompletedAtDesc(UUID doctorId, ResultStatus status);

    List<TestResult> findTop200ByReviewingDoctorIdAndStatusAndReviewedAtIsNullOrderByCompletedAtDesc(
            UUID doctorId, ResultStatus status);

    List<TestResult> findTop200ByReviewingDoctorIdAndStatusAndReviewedAtIsNotNullOrderByCompletedAtDesc(
            UUID doctorId, ResultStatus status);

    Optional<TestResult> findByIdAndReviewingDoctorId(UUID id, UUID reviewingDoctorId);

    /** Completed walk-in results (no order) that no doctor has been assigned to yet. */
    List<TestResult> findByFacilityIdAndStatusAndTestOrderIdIsNullAndReviewingDoctorIdIsNullOrderByCompletedAtDesc(
            UUID facilityId, ResultStatus status);
}
