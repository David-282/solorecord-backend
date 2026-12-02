package com.solorecord.solorecord_backend.outbreak.data.model;

import com.solorecord.solorecord_backend.lab.data.model.TestType;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Aggregate only: no patient, result or doctor is referenced, so an alert cannot identify anyone.
 * geographyScope and geographyId pin the area so alerts can be matched to the admins in it.
 */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "outbreak_alerts", indexes = {
        @Index(name = "idx_alert_area", columnList = "geographyScope,geographyId"),
        @Index(name = "idx_alert_status", columnList = "status")
})
public class OutbreakAlert {

    public static final String DECISION_DISMISSAL_CONFIRMED = "DISMISSAL_CONFIRMED";
    public static final String DECISION_REOPENED = "REOPENED";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private TestType condition;

    @Column(nullable = false)
    private int caseCount;

    /** Human-readable area, e.g. "Ikeja LGA, Lagos". */
    @Column(nullable = false, updatable = false)
    private String geography;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false)
    private GeographyScope geographyScope;

    @Column(nullable = false, updatable = false)
    private UUID geographyId;

    @Column(nullable = false)
    private LocalDateTime windowStart;

    @Column(nullable = false)
    private LocalDateTime windowEnd;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AlertStatus status;

    @Column(nullable = false, updatable = false)
    private LocalDateTime detectedAt;

    private UUID escalatedBy;
    private LocalDateTime escalatedAt;

    @Column(length = 500)
    private String dismissalReason;

    private UUID reviewedBySuperAdmin;
    private String reviewDecision;

    public OutbreakAlert(TestType condition, int caseCount, String geography, GeographyScope geographyScope,
                         UUID geographyId, LocalDateTime windowStart, LocalDateTime windowEnd) {
        this.condition = condition;
        this.caseCount = caseCount;
        this.geography = geography;
        this.geographyScope = geographyScope;
        this.geographyId = geographyId;
        this.windowStart = windowStart;
        this.windowEnd = windowEnd;
        this.status = AlertStatus.OPEN;
        this.detectedAt = LocalDateTime.now();
    }

    /** New cases while the alert is still running update it instead of raising another. */
    public void refresh(int caseCount, LocalDateTime windowStart, LocalDateTime windowEnd) {
        this.caseCount = caseCount;
        this.windowStart = windowStart;
        this.windowEnd = windowEnd;
    }

    public boolean isActionable() {
        return status == AlertStatus.OPEN || status == AlertStatus.REOPENED;
    }

    public void escalate(UUID adminId) {
        this.status = AlertStatus.ESCALATED;
        this.escalatedBy = adminId;
        this.escalatedAt = LocalDateTime.now();
    }

    public void dismiss(String reason) {
        this.status = AlertStatus.DISMISSED;
        this.dismissalReason = reason;
        this.reviewedBySuperAdmin = null;
        this.reviewDecision = null;
    }

    public boolean awaitsReview() {
        return status == AlertStatus.DISMISSED && reviewedBySuperAdmin == null;
    }

    public void confirmDismissal(UUID superAdminId) {
        this.reviewedBySuperAdmin = superAdminId;
        this.reviewDecision = DECISION_DISMISSAL_CONFIRMED;
    }

    public void reopen(UUID superAdminId) {
        this.status = AlertStatus.REOPENED;
        this.reviewedBySuperAdmin = superAdminId;
        this.reviewDecision = DECISION_REOPENED;
    }
}
