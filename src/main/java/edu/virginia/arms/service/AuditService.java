package edu.virginia.arms.service;

import edu.virginia.arms.entity.AuditLog;
import edu.virginia.arms.repository.AuditLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/**
 * Service for audit logging. Every change to attestation data is recorded here.
 * The single-pane-of-glass for compliance and investigation.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogRepository auditLogRepository;

    public void logCreate(String entityType, UUID entityId, String actorId,
                          String actorName, Map<String, Object> values) {
        AuditLog entry = AuditLog.forCreate(entityType, entityId, actorId, actorName, values);
        auditLogRepository.save(entry);
    }

    public void logUpdate(String entityType, UUID entityId, String actorId,
                          String actorName, Map<String, Object> oldValues,
                          Map<String, Object> newValues, String reason) {
        AuditLog entry = AuditLog.forUpdate(entityType, entityId, actorId, actorName,
                oldValues, newValues, reason);
        auditLogRepository.save(entry);
    }

    public void logDecision(String entityType, UUID entityId, String actorId,
                            String actorName, String reason, Map<String, Object> decisionData) {
        AuditLog entry = AuditLog.forDecision(entityType, entityId, actorId, actorName, reason, decisionData);
        auditLogRepository.save(entry);
    }

    @Transactional(readOnly = true)
    public Page<AuditLog> search(String entityType, String action, String actorId,
                                  Instant from, Instant to, Pageable pageable) {
        if (entityType != null && action != null) {
            return auditLogRepository.findByEntityAndAction(entityType, action, pageable);
        }
        if (actorId != null) {
            return auditLogRepository.findByActor(actorId, pageable);
        }
        if (from != null && to != null) {
            return auditLogRepository.findByDateRange(from, to, pageable);
        }
        return auditLogRepository.findAll(pageable);
    }
}
