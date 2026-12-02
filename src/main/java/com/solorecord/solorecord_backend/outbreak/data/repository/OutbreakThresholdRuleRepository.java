package com.solorecord.solorecord_backend.outbreak.data.repository;

import com.solorecord.solorecord_backend.lab.data.model.TestType;
import com.solorecord.solorecord_backend.outbreak.data.model.OutbreakThresholdRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface OutbreakThresholdRuleRepository extends JpaRepository<OutbreakThresholdRule, UUID> {

    Optional<OutbreakThresholdRule> findByCondition(TestType condition);

    List<OutbreakThresholdRule> findAllByOrderByConditionAsc();
}
