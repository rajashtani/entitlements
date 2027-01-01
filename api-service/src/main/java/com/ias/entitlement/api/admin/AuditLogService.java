package com.ias.entitlement.api.admin;

import com.ias.entitlement.api.entity.AuditLogEntity;
import com.ias.entitlement.api.repository.AuditLogRepository;
import com.ias.entitlement.api.security.IasUserPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Writes immutable baseline audit rows to {@code entitlement_audit_log} for admin and runtime 4-eyes mutations.
 */
@Service
@RequiredArgsConstructor
public class AuditLogService {

    public static final String MODULE_MFE_ADMIN = "MFE_Admin";

    private final AuditLogRepository auditLogRepository;

    public void logAdminAction(
            IasUserPrincipal actor,
            String action,
            String recordId,
            String targetFirm,
            Map<String, Object> details
    ) {
        String onBehalfOfFirm = targetFirm != null
                ? targetFirm
                : (actor.externalFirm() != null ? actor.externalFirm() : actor.profile().onBehalfOfFirm());

        logAction(actor.loginId(), onBehalfOfFirm, MODULE_MFE_ADMIN, action, recordId, details);
    }

    public void logAction(
            String actorId,
            String onBehalfOfFirm,
            String module,
            String action,
            String recordId,
            Map<String, Object> details
    ) {
        auditLogRepository.saveAndFlush(new AuditLogEntity(
                UUID.randomUUID().toString(),
                actorId,
                onBehalfOfFirm,
                action,
                module,
                recordId,
                Instant.now(),
                details == null ? Map.of() : details
        ));
    }
}
