package com.solorecord.solorecord_backend.outbreak.data.model;

import java.util.EnumSet;
import java.util.Set;

public enum AlertStatus {
    OPEN,
    ESCALATED,
    DISMISSED,
    REOPENED;

    /** Statuses that count as "the same alert still running", so no second alert is raised. */
    public static final Set<AlertStatus> ACTIVE = EnumSet.of(OPEN, ESCALATED, REOPENED);
}
