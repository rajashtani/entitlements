package com.ias.entitlement.api.admin;

import com.ias.entitlement.api.security.IasUserPrincipal;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Writes immutable baseline audit rows to {@code entitlement_audit_log} for every Phase 1.1
 * create, edit, assign, approve, reject, deactivate, and user-disable mutation.
 */
@Service
public class AuditLogService {

    public static final String MODULE_MFE_ADMIN = "MFE_Admin";

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    public AuditLogService(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
    }

    public void logAdminAction(
            IasUserPrincipal actor,
            String action,
            String recordId,
            String targetFirm,
            Map<String, Object> details
    ) {
        String actorId = actor.loginId();
        String onBehalfOfFirm = targetFirm != null
                ? targetFirm
                : (actor.externalFirm() != null ? actor.externalFirm() : actor.profile().onBehalfOfFirm());

        String detailsJson = objectMapper.writeValueAsString(details == null ? Map.of() : details);

        jdbcClient.sql("""
                INSERT INTO entitlement_audit_log
                    (id, actor_id, on_behalf_of_firm, action, module, record_id, created_at, details_json)
                VALUES
                    (:id, :actorId, :onBehalfOfFirm, :action, :module, :recordId, :createdAt, :detailsJson)
                """)
                .param("id", UUID.randomUUID().toString())
                .param("actorId", actorId)
                .param("onBehalfOfFirm", onBehalfOfFirm)
                .param("action", action)
                .param("module", MODULE_MFE_ADMIN)
                .param("recordId", recordId)
                .param("createdAt", Timestamp.from(Instant.now()))
                .param("detailsJson", detailsJson)
                .update();
    }
}
