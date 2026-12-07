package com.solorecord.solorecord_backend.outbreak.config;

import com.solorecord.solorecord_backend.lab.data.model.TestType;
import com.solorecord.solorecord_backend.outbreak.data.model.GeographyScope;
import com.solorecord.solorecord_backend.outbreak.data.model.OutbreakThresholdRule;
import com.solorecord.solorecord_backend.outbreak.data.repository.OutbreakThresholdRuleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Adds a starter rule for each monitored condition that has none yet. Existing rules are never
 * overwritten, so changes made by the super admin survive restarts.
 *
 * Sources: Nigeria's national IDSR technical guidelines (NCDC), which follow WHO AFRO IDSR.
 *  - LASSA_FEVER: guideline threshold is a single case. Window is ours (21 days, the incubation period).
 *  - CHOLERA: guideline threshold is a single case. Window is ours.
 *  - MENINGITIS: guideline epidemic threshold for populations under 30,000 is 5 cases in 1 week.
 *  - MALARIA: guideline threshold is relative to a local baseline (above the 3rd quartile of a
 *    non-epidemic period). We have no baseline, so the count is a PLACEHOLDER.
 *  - TYPHOID, COVID_19, TUBERCULOSIS, HIV, HEPATITIS_B: no numeric threshold found in the guidelines.
 *    These are PLACEHOLDERS to be set by the super admin.
 */
@Component
@RequiredArgsConstructor
public class OutbreakRuleSeeder implements ApplicationRunner {

    private final OutbreakThresholdRuleRepository ruleRepository;

    @Override
    public void run(ApplicationArguments args) {
        List<OutbreakThresholdRule> defaults = List.of(
                new OutbreakThresholdRule(TestType.LASSA_FEVER, 1, 21, GeographyScope.LGA),
                new OutbreakThresholdRule(TestType.CHOLERA, 1, 7, GeographyScope.LGA),
                new OutbreakThresholdRule(TestType.MENINGITIS, 5, 7, GeographyScope.LGA),
                new OutbreakThresholdRule(TestType.MALARIA, 30, 14, GeographyScope.LGA),
                new OutbreakThresholdRule(TestType.TYPHOID, 10, 14, GeographyScope.LGA),
                new OutbreakThresholdRule(TestType.COVID_19, 10, 14, GeographyScope.LGA),
                new OutbreakThresholdRule(TestType.TUBERCULOSIS, 10, 30, GeographyScope.LGA),
                new OutbreakThresholdRule(TestType.HIV, 10, 30, GeographyScope.LGA),
                new OutbreakThresholdRule(TestType.HEPATITIS_B, 5, 30, GeographyScope.LGA));

        for (OutbreakThresholdRule rule : defaults) {
            if (ruleRepository.findByCondition(rule.getCondition()).isEmpty()) {
                ruleRepository.save(rule);
            }
        }
    }
}
