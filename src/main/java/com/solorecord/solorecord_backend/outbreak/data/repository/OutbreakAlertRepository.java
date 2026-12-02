package com.solorecord.solorecord_backend.outbreak.data.repository;

import com.solorecord.solorecord_backend.lab.data.model.TestType;
import com.solorecord.solorecord_backend.outbreak.data.model.AlertStatus;
import com.solorecord.solorecord_backend.outbreak.data.model.GeographyScope;
import com.solorecord.solorecord_backend.outbreak.data.model.OutbreakAlert;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface OutbreakAlertRepository extends JpaRepository<OutbreakAlert, UUID> {

    Optional<OutbreakAlert> findFirstByConditionAndGeographyScopeAndGeographyIdAndStatusIn(
            TestType condition, GeographyScope scope, UUID geographyId, Collection<AlertStatus> statuses);

    List<OutbreakAlert> findByGeographyScopeAndGeographyId(GeographyScope scope, UUID geographyId);

    List<OutbreakAlert> findAllByOrderByDetectedAtDesc();
}
