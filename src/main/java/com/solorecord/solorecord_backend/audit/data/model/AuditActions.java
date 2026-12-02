package com.solorecord.solorecord_backend.audit.data.model;

public final class AuditActions {

    private AuditActions() {
    }

    public static final String ACCESS_REQUESTED = "ACCESS_REQUESTED";
    public static final String ACCESS_GRANTED = "ACCESS_GRANTED";
    public static final String ACCESS_DENIED = "ACCESS_DENIED";
    public static final String ACCESS_REVOKED = "ACCESS_REVOKED";
    public static final String ACCESS_ATTEMPT_DENIED = "ACCESS_ATTEMPT_DENIED";

    public static final String DIAGNOSIS_RECORDED = "DIAGNOSIS_RECORDED";
    public static final String PRESCRIPTION_RECORDED = "PRESCRIPTION_RECORDED";
    public static final String ALLERGY_RECORDED = "ALLERGY_RECORDED";
    public static final String VISIT_NOTE_RECORDED = "VISIT_NOTE_RECORDED";
    public static final String RECORD_VIEWED = "RECORD_VIEWED";
    public static final String PATIENT_LOOKUP = "PATIENT_LOOKUP";

    public static final String TEST_ORDERED = "TEST_ORDERED";
    public static final String TEST_RESULT_ENTERED = "TEST_RESULT_ENTERED";
    public static final String TEST_RESULT_COMPLETED = "TEST_RESULT_COMPLETED";
    public static final String TEST_RESULT_ROUTED = "TEST_RESULT_ROUTED";

    public static final String FACILITY_APPROVED = "FACILITY_APPROVED";
    public static final String FACILITY_REJECTED = "FACILITY_REJECTED";
    public static final String STAFF_ONBOARDED = "STAFF_ONBOARDED";
    public static final String STAFF_DEACTIVATED = "STAFF_DEACTIVATED";
    public static final String STAFF_REACTIVATED = "STAFF_REACTIVATED";
}
