package com.solorecord.solorecord_backend.audit.service;

import com.solorecord.solorecord_backend.audit.data.model.AuditActions;
import com.solorecord.solorecord_backend.audit.data.model.AuditLog;
import com.solorecord.solorecord_backend.audit.data.repository.AuditLogRepository;
import com.solorecord.solorecord_backend.audit.dto.response.AuditLogResponse;
import com.solorecord.solorecord_backend.audit.dto.response.PageResponse;
import com.solorecord.solorecord_backend.facility.service.FacilityService;
import com.solorecord.solorecord_backend.identity.service.UserService;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuditLogServiceImpl implements AuditLogService {

    private static final int MAX_PAGE_SIZE = 100;

    private final AuditLogRepository auditLogRepository;
    private final UserService userService;
    private final FacilityService facilityService;

    @Override
    @Transactional
    public void log(UUID actorUserId, String action, String entityType, UUID entityId,
                    UUID patientId, UUID facilityId, String details) {
        auditLogRepository.save(new AuditLog(actorUserId, action, entityType, entityId, patientId, facilityId, details));
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void logInNewTransaction(UUID actorUserId, String action, String entityType, UUID entityId,
                                    UUID patientId, UUID facilityId, String details) {
        auditLogRepository.save(new AuditLog(actorUserId, action, entityType, entityId, patientId, facilityId, details));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AuditLogResponse> forPatient(UUID patientId, int page, int size) {
        return toPage(auditLogRepository.findByPatientId(patientId, pageable(page, size)));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AuditLogResponse> forFacility(UUID facilityId, int page, int size) {
        return toPage(auditLogRepository.findByFacilityId(facilityId, pageable(page, size)));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<AuditLogResponse> search(UUID patientId, UUID actorUserId, String action,
                                                 LocalDateTime from, LocalDateTime to, int page, int size) {
        Specification<AuditLog> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (patientId != null) {
                predicates.add(cb.equal(root.get("patientId"), patientId));
            }
            if (actorUserId != null) {
                predicates.add(cb.equal(root.get("actorUserId"), actorUserId));
            }
            if (action != null && !action.isBlank()) {
                predicates.add(cb.equal(root.get("action"), action.strip().toUpperCase()));
            }
            if (from != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.<LocalDateTime>get("timestamp"), from));
            }
            if (to != null) {
                predicates.add(cb.lessThanOrEqualTo(root.<LocalDateTime>get("timestamp"), to));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
        return toPage(auditLogRepository.findAll(spec, pageable(page, size)));
    }

    private Pageable pageable(int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        return PageRequest.of(Math.max(page, 0), safeSize, Sort.by(Sort.Direction.DESC, "timestamp"));
    }

    /** Resolves names once per distinct user and facility. A name that cannot be found is left null. */
    private PageResponse<AuditLogResponse> toPage(Page<AuditLog> page) {
        Map<UUID, String> userNames = new HashMap<>();
        Map<UUID, String> facilityNames = new HashMap<>();

        List<AuditLogResponse> content = page.getContent().stream().map(a -> new AuditLogResponse(
                a.getId(),
                a.getActorUserId(),
                userNames.computeIfAbsent(a.getActorUserId(), this::userName),
                a.getAction(),
                a.getEntityType(),
                a.getEntityId(),
                a.getPatientId(),
                a.getFacilityId(),
                a.getFacilityId() == null ? null
                        : facilityNames.computeIfAbsent(a.getFacilityId(), this::facilityName),
                a.getTimestamp(),
                a.getDetails())).toList();

        return new PageResponse<>(content, page.getNumber(), page.getSize(),
                page.getTotalElements(), page.getTotalPages());
    }

    private String userName(UUID id) {
        // The system actor has no account. Looking it up would throw inside a transactional
        // method and mark the whole search transaction rollback-only, so it never goes to the user service.
        if (AuditActions.SYSTEM_ACTOR.equals(id)) {
            return "System";
        }
        try {
            return userService.getUserContact(id).fullName();
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private String facilityName(UUID id) {
        try {
            return facilityService.getFacilityName(id);
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
