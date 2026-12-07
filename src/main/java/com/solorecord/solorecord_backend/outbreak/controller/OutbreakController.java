package com.solorecord.solorecord_backend.outbreak.controller;

import com.solorecord.solorecord_backend.identity.data.model.User;
import com.solorecord.solorecord_backend.identity.security.CustomUserDetails;
import com.solorecord.solorecord_backend.lab.data.model.TestType;
import com.solorecord.solorecord_backend.outbreak.data.model.AlertStatus;
import com.solorecord.solorecord_backend.outbreak.dto.request.DismissRequest;
import com.solorecord.solorecord_backend.outbreak.dto.request.ReviewRequest;
import com.solorecord.solorecord_backend.outbreak.dto.request.RuleRequest;
import com.solorecord.solorecord_backend.outbreak.dto.response.AlertResponse;
import com.solorecord.solorecord_backend.outbreak.dto.response.RuleResponse;
import com.solorecord.solorecord_backend.outbreak.service.OutbreakAlertService;
import com.solorecord.solorecord_backend.outbreak.service.OutbreakRuleService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/outbreak")
@RequiredArgsConstructor
public class OutbreakController {

    private final OutbreakRuleService ruleService;
    private final OutbreakAlertService alertService;

    // ---- rules (super admin) ----

    @GetMapping("/rules")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<List<RuleResponse>> listRules() {
        return ResponseEntity.ok(ruleService.listRules());
    }

    /** Creates or changes the rule for a condition. */
    @PutMapping("/rules/{condition}")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<RuleResponse> saveRule(@PathVariable TestType condition,
                                                 @Valid @RequestBody RuleRequest request) {
        return ResponseEntity.ok(ruleService.saveRule(condition, request));
    }

    // ---- alerts ----

    /** Facility admin: alerts for their LGA and state. Super admin: all alerts. Optional ?status=. */
    @GetMapping("/alerts")
    @PreAuthorize("hasAnyRole('FACILITY_ADMIN','SUPER_ADMIN')")
    public ResponseEntity<List<AlertResponse>> listAlerts(@RequestParam(required = false) AlertStatus status,
                                                          @AuthenticationPrincipal CustomUserDetails principal) {
        User user = principal.getUser();
        if (user.getFacilityId() == null) {
            return ResponseEntity.ok(alertService.listAll(status));
        }
        return ResponseEntity.ok(alertService.listForFacility(user.getFacilityId(), status));
    }

    @GetMapping("/alerts/{alertId}")
    @PreAuthorize("hasAnyRole('FACILITY_ADMIN','SUPER_ADMIN')")
    public ResponseEntity<AlertResponse> getAlert(@PathVariable UUID alertId,
                                                  @AuthenticationPrincipal CustomUserDetails principal) {
        User user = principal.getUser();
        if (user.getFacilityId() == null) {
            return ResponseEntity.ok(alertService.getAny(alertId));
        }
        return ResponseEntity.ok(alertService.getForFacility(alertId, user.getFacilityId()));
    }

    @PatchMapping("/alerts/{alertId}/escalate")
    @PreAuthorize("hasRole('FACILITY_ADMIN')")
    public ResponseEntity<AlertResponse> escalate(@PathVariable UUID alertId,
                                                  @AuthenticationPrincipal CustomUserDetails principal) {
        User admin = principal.getUser();
        return ResponseEntity.ok(alertService.escalate(alertId, admin.getId(), admin.getFacilityId()));
    }

    @PatchMapping("/alerts/{alertId}/dismiss")
    @PreAuthorize("hasRole('FACILITY_ADMIN')")
    public ResponseEntity<AlertResponse> dismiss(@PathVariable UUID alertId,
                                                 @Valid @RequestBody DismissRequest request,
                                                 @AuthenticationPrincipal CustomUserDetails principal) {
        User admin = principal.getUser();
        return ResponseEntity.ok(alertService.dismiss(alertId, admin.getId(), admin.getFacilityId(), request.reason()));
    }

    @PatchMapping("/alerts/{alertId}/review")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ResponseEntity<AlertResponse> review(@PathVariable UUID alertId,
                                                @Valid @RequestBody ReviewRequest request,
                                                @AuthenticationPrincipal CustomUserDetails principal) {
        return ResponseEntity.ok(alertService.review(alertId, principal.getUser().getId(), request.decision()));
    }
}
