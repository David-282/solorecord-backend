package com.solorecord.solorecord_backend.audit.controller;

import com.solorecord.solorecord_backend.audit.dto.response.AuditLogResponse;
import com.solorecord.solorecord_backend.audit.dto.response.PageResponse;
import com.solorecord.solorecord_backend.audit.service.AuditLogService;
import com.solorecord.solorecord_backend.identity.security.CustomUserDetails;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.UUID;

/** Read-only. Entries come back newest first, one page at a time (size capped at 100). */
@RestController
@RequestMapping("/api/v1/audit")
@RequiredArgsConstructor
public class AuditController {

    private final AuditLogService auditLogService;

    /** A patient sees who touched their record and when. */
    @GetMapping("/me")
    @PreAuthorize("hasRole('PATIENT')")
    public ResponseEntity<PageResponse<AuditLogResponse>> mine(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.ok(auditLogService.forPatient(principal.getUser().getId(), page, size));
    }

    /** A facility admin sees activity at their own facility. */
    @GetMapping("/facility")
    @PreAuthorize("hasRole('FACILITY_ADMIN')")
    public ResponseEntity<PageResponse<AuditLogResponse>> forMyFacility(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.ok(auditLogService.forFacility(principal.getUser().getFacilityId(), page, size));
    }

    /** A super admin sees everything and can filter. from/to are ISO date-times, e.g. 2026-11-30T00:00:00. */
    @GetMapping
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<PageResponse<AuditLogResponse>> search(
            @RequestParam(required = false) UUID patientId,
            @RequestParam(required = false) UUID actorUserId,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(auditLogService.search(patientId, actorUserId, action, from, to, page, size));
    }
}
