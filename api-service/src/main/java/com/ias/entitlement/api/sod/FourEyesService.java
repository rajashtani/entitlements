package com.ias.entitlement.api.sod;

import com.ias.entitlement.api.security.IasUserPrincipal;
import com.ias.entitlement.contract.CapabilityRequest;
import com.ias.entitlement.contract.Decision;
import com.ias.entitlement.contract.EntitlementEvaluator;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Runtime 4-Eyes Separation of Duties ({@code SOD-01} &amp; {@code SOD-02}) evaluator and immutable audit logger.
 * <ul>
 *   <li>Enforces {@code Maker_ID != Checker_ID} on {@code Check_L1}, {@code Check_L2}, {@code Attest}, and MFE Admin approvals.</li>
 *   <li>Explicitly allows human {@code Check_L1} affirmation when {@code maker_id == "SYSTEM_EPIM"}.</li>
 *   <li>Logs {@code actor_id} and {@code on_behalf_of_firm} to {@code entitlement_audit_log}.</li>
 * </ul>
 */
@Service
public class FourEyesService {

    public static final String SYSTEM_EPIM = "SYSTEM_EPIM";
    private static final Set<String> FOUR_EYES_ACTIONS = Set.of("CHECK_L1", "CHECK_L2", "ATTEST", "APPROVE");

    private static final Map<String, String> MODULE_TO_SLUG = Map.of(
            "Dashboards", "dashboards",
            "Issuance_Mgmt", "issuance",
            "Trade_Settlement_Mgmt", "trade-settlement",
            "Payments", "payments",
            "Corporate_Actions", "corporate-actions",
            "Ledger", "ledger",
            "Reconciliation", "reconciliation",
            "Reports", "reports",
            "MFE_Admin", "admin"
    );

    private final JdbcClient jdbcClient;
    private final EntitlementEvaluator evaluator;
    private final ObjectMapper objectMapper;

    public FourEyesService(JdbcClient jdbcClient, EntitlementEvaluator evaluator, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.evaluator = evaluator;
        this.objectMapper = objectMapper;
    }

    public FourEyesEvaluationResult evaluate(IasUserPrincipal principal, FourEyesRequest request) {
        String actorId = principal.profile().loginId();
        String onBehalfOfFirm = principal.profile().onBehalfOfFirm();
        String normalizedAction = request.action().trim();
        String upperAction = normalizedAction.toUpperCase(Locale.ROOT);
        String capabilityKey = resolveCapabilityKey(request.module(), upperAction);

        if (principal.disabled()) {
            FourEyesEvaluationResult disabledResult = new FourEyesEvaluationResult(
                    false,
                    "USER_DISABLED",
                    capabilityKey,
                    List.of("user:not_disabled"),
                    "USER_DISABLED_BY_FIRM_ADMIN",
                    request.makerId(),
                    actorId,
                    onBehalfOfFirm,
                    evaluator.mappingVersion()
            );
            writeAuditLog(actorId, onBehalfOfFirm, normalizedAction, request.module(), request.recordId(), disabledResult);
            return disabledResult;
        }

        // 1. Check capability via compiled Kotlin policy evaluator
        Decision capabilityDecision = evaluator.evaluate(new CapabilityRequest(
                capabilityKey,
                principal.profile(),
                principal.eems(),
                principal.mfe()
        ));

        Optional<WorkflowStateRow> stateOpt = findWorkflowState(request.recordId());
        String makerId = stateOpt.map(WorkflowStateRow::makerId).orElse(request.makerId());
        String checkerL1Id = stateOpt.map(WorkflowStateRow::checkerL1Id).orElse(null);

        if (!capabilityDecision.allowed()) {
            FourEyesEvaluationResult result = new FourEyesEvaluationResult(
                    false,
                    "CAPABILITY_DENIED",
                    capabilityKey,
                    capabilityDecision.missing(),
                    capabilityDecision.reason(),
                    makerId,
                    actorId,
                    onBehalfOfFirm,
                    capabilityDecision.mappingVersion()
            );
            writeAuditLog(actorId, onBehalfOfFirm, normalizedAction, request.module(), request.recordId(), result);
            return result;
        }

        // 2. Enforce Runtime 4-Eyes (SOD-01 & SOD-02)
        if (FOUR_EYES_ACTIONS.contains(upperAction) && makerId != null && !makerId.isBlank()) {
            boolean isSystemEpim = SYSTEM_EPIM.equalsIgnoreCase(makerId);

            if (!isSystemEpim && makerId.equalsIgnoreCase(actorId)) {
                String rule = "Payments".equalsIgnoreCase(request.module()) ? "SOD-01/SOD-02" : "SOD-02";
                String reason = rule + " violation: actor '" + actorId
                        + "' cannot perform " + normalizedAction + " on record '" + request.recordId()
                        + "' because Maker_ID == Checker_ID";
                FourEyesEvaluationResult result = new FourEyesEvaluationResult(
                        false,
                        rule,
                        capabilityKey,
                        List.of("sod:maker_id_not_equal_checker_id"),
                        reason,
                        makerId,
                        actorId,
                        onBehalfOfFirm,
                        evaluator.mappingVersion()
                );
                writeAuditLog(actorId, onBehalfOfFirm, normalizedAction, request.module(), request.recordId(), result);
                return result;
            }

            if ("CHECK_L2".equals(upperAction) && checkerL1Id != null && checkerL1Id.equalsIgnoreCase(actorId)) {
                String reason = "SOD-02 violation: Check_L2 actor '" + actorId
                        + "' must be independent from Check_L1 actor '" + checkerL1Id + "'";
                FourEyesEvaluationResult result = new FourEyesEvaluationResult(
                        false,
                        "SOD-02",
                        capabilityKey,
                        List.of("sod:checker_l2_independent_from_checker_l1"),
                        reason,
                        makerId,
                        actorId,
                        onBehalfOfFirm,
                        evaluator.mappingVersion()
                );
                writeAuditLog(actorId, onBehalfOfFirm, normalizedAction, request.module(), request.recordId(), result);
                return result;
            }
        }

        String reason = SYSTEM_EPIM.equalsIgnoreCase(makerId)
                ? "Allowed: human " + normalizedAction + " permitted for automated SYSTEM_EPIM record '" + request.recordId() + "'"
                : "Allowed: runtime 4-eyes satisfied (Maker_ID=" + makerId + ", Checker_ID=" + actorId + ")";

        FourEyesEvaluationResult result = new FourEyesEvaluationResult(
                true,
                "PASSED",
                capabilityKey,
                List.of(),
                reason,
                makerId,
                actorId,
                onBehalfOfFirm,
                evaluator.mappingVersion()
        );
        writeAuditLog(actorId, onBehalfOfFirm, normalizedAction, request.module(), request.recordId(), result);
        return result;
    }

    private Optional<WorkflowStateRow> findWorkflowState(String recordId) {
        return jdbcClient.sql("""
                SELECT record_id, module, maker_id, checker_l1_id, checker_l2_id, status
                FROM workflow_four_eyes_state
                WHERE record_id = :recordId
                """)
                .param("recordId", recordId)
                .query((rs, rowNum) -> new WorkflowStateRow(
                        rs.getString("record_id"),
                        rs.getString("module"),
                        rs.getString("maker_id"),
                        rs.getString("checker_l1_id"),
                        rs.getString("checker_l2_id"),
                        rs.getString("status")
                ))
                .optional();
    }

    private void writeAuditLog(
            String actorId,
            String onBehalfOfFirm,
            String action,
            String module,
            String recordId,
            FourEyesEvaluationResult result
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("allowed", result.allowed());
        details.put("rule", result.rule());
        details.put("capability", result.capability());
        details.put("makerId", result.makerId());
        details.put("reason", result.reason());
        details.put("mappingVersion", result.mappingVersion());

        String detailsJson = objectMapper.writeValueAsString(details);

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
                .param("module", module)
                .param("recordId", recordId)
                .param("createdAt", Timestamp.from(Instant.now()))
                .param("detailsJson", detailsJson)
                .update();
    }

    private static String resolveCapabilityKey(String module, String upperAction) {
        String moduleSlug = MODULE_TO_SLUG.getOrDefault(module, module.toLowerCase(Locale.ROOT));
        if ("MFE_Admin".equalsIgnoreCase(module) && "APPROVE".equals(upperAction)) {
            return "ui:action:admin:admin";
        }
        String actionSlug = upperAction.toLowerCase(Locale.ROOT);
        return "ui:action:" + moduleSlug + ":" + actionSlug;
    }

    private record WorkflowStateRow(
            String recordId,
            String module,
            String makerId,
            String checkerL1Id,
            String checkerL2Id,
            String status
    ) {
    }

    public record FourEyesRequest(
            String recordId,
            String module,
            String action,
            String makerId
    ) {
    }

    public record FourEyesEvaluationResult(
            boolean allowed,
            String rule,
            String capability,
            List<String> missing,
            String reason,
            String makerId,
            String actorId,
            String onBehalfOfFirm,
            String mappingVersion
    ) {
    }
}
