package com.solorecord.solorecord_backend.audit.data.model;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/** Append-only: every column is non-updatable and there are no setters. */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "audit_logs", indexes = {
        @Index(name = "idx_audit_patient", columnList = "patientId"),
        @Index(name = "idx_audit_actor", columnList = "actorUserId"),
        @Index(name = "idx_audit_facility", columnList = "facilityId"),
        @Index(name = "idx_audit_timestamp", columnList = "timestamp")
})
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, updatable = false)
    private UUID actorUserId;

    @Column(nullable = false, updatable = false)
    private String action;

    @Column(nullable = false, updatable = false)
    private String entityType;

    @Column(updatable = false)
    private UUID entityId;

    /** The patient whose record the action concerns, when there is one. */
    @Column(updatable = false)
    private UUID patientId;

    /** Facility the action happened at; lets a facility admin see their own facility's activity. */
    @Column(updatable = false)
    private UUID facilityId;

    @Column(nullable = false, updatable = false)
    private LocalDateTime timestamp;

    /** Never clinical content: only what kind of action happened. */
    @Column(length = 500, updatable = false)
    private String details;

    public AuditLog(UUID actorUserId, String action, String entityType, UUID entityId,
                    UUID patientId, UUID facilityId, String details) {
        this.actorUserId = actorUserId;
        this.action = action;
        this.entityType = entityType;
        this.entityId = entityId;
        this.patientId = patientId;
        this.facilityId = facilityId;
        this.details = details;
        this.timestamp = LocalDateTime.now();
    }
}
