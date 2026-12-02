package com.solorecord.solorecord_backend.outbreak.service;

import com.solorecord.solorecord_backend.lab.data.model.TestType;
import com.solorecord.solorecord_backend.outbreak.data.model.OutbreakThresholdRule;
import com.solorecord.solorecord_backend.outbreak.data.repository.OutbreakThresholdRuleRepository;
import com.solorecord.solorecord_backend.outbreak.dto.request.RuleRequest;
import com.solorecord.solorecord_backend.outbreak.dto.response.RuleResponse;
import com.solorecord.solorecord_backend.outbreak.exception.InvalidRuleException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class OutbreakRuleService {

    private final OutbreakThresholdRuleRepository ruleRepository;

    @Transactional(readOnly = true)
    public List<RuleResponse> listRules() {
        return ruleRepository.findAllByOrderByConditionAsc().stream().map(this::toResponse).toList();
    }

    /** Creates the rule for a condition or changes the existing one. OTHER has no rule: it is never counted. */
    @Transactional
    public RuleResponse saveRule(TestType condition, RuleRequest request) {
        if (condition == TestType.OTHER) {
            throw new InvalidRuleException("OTHER tests are not monitored, so they cannot have a rule");
        }

        OutbreakThresholdRule rule = ruleRepository.findByCondition(condition).orElse(null);
        if (rule == null) {
            rule = ruleRepository.save(new OutbreakThresholdRule(
                    condition, request.minCaseCount(), request.timeWindowDays(), request.geographyScope()));
        } else {
            rule.update(request.minCaseCount(), request.timeWindowDays(), request.geographyScope());
        }
        return toResponse(rule);
    }

    private RuleResponse toResponse(OutbreakThresholdRule r) {
        return new RuleResponse(r.getCondition(), r.getMinCaseCount(), r.getTimeWindowDays(), r.getGeographyScope());
    }
}
