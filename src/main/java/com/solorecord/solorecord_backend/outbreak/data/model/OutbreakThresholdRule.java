package com.solorecord.solorecord_backend.outbreak.data.model;

import com.solorecord.solorecord_backend.lab.data.model.TestType;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

/** One rule per condition. A case is a completed positive lab result of that test type. */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "outbreak_threshold_rules")
public class OutbreakThresholdRule {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, unique = true, updatable = false)
    private TestType condition;

    @Column(nullable = false)
    private int minCaseCount;

    @Column(nullable = false)
    private int timeWindowDays;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private GeographyScope geographyScope;

    public OutbreakThresholdRule(TestType condition, int minCaseCount, int timeWindowDays,
                                 GeographyScope geographyScope) {
        this.condition = condition;
        this.minCaseCount = minCaseCount;
        this.timeWindowDays = timeWindowDays;
        this.geographyScope = geographyScope;
    }

    public void update(int minCaseCount, int timeWindowDays, GeographyScope geographyScope) {
        this.minCaseCount = minCaseCount;
        this.timeWindowDays = timeWindowDays;
        this.geographyScope = geographyScope;
    }
}
