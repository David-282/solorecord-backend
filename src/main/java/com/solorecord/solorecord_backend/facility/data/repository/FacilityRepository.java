package com.solorecord.solorecord_backend.facility.data.repository;

import com.solorecord.solorecord_backend.facility.data.model.Facility;
import com.solorecord.solorecord_backend.facility.data.model.FacilityStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface FacilityRepository extends JpaRepository<Facility, UUID> {

    Optional<Facility> findById (UUID id);

    Optional<Facility> findByLicenseNumber(String licenseNumber);

    boolean existsByLicenseNumberAndStatus(String licenseNumber, FacilityStatus status);

    List<Facility> findByStatusOrderBySubmittedAtAsc(FacilityStatus status);

    @Query("select f.id from Facility f where f.status = :status and f.lgaId = :lgaId")
    List<UUID> findIdsByStatusAndLgaId(@Param("status") FacilityStatus status, @Param("lgaId") UUID lgaId);

    @Query("select f.id from Facility f where f.status = :status "
            + "and f.lgaId in (select l.id from Lga l where l.stateId = :stateId)")
    List<UUID> findIdsByStatusAndStateId(@Param("status") FacilityStatus status, @Param("stateId") UUID stateId);
}
