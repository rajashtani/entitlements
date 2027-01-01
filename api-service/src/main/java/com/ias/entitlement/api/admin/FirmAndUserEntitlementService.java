package com.ias.entitlement.api.admin;

import com.ias.entitlement.api.eems.EemsPayloadProvider;
import com.ias.entitlement.api.mfe.MfeContextService;
import com.ias.entitlement.api.security.IasUserPrincipal;
import com.ias.entitlement.contract.EemsPayload;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Manages {@code firm_settings}, {@code firm_entitlements} ceilings, internal/external {@code user_entitlements},
 * Data Group assignments &amp; subsetting, and proactive firm user portal disablement.
 */
@Service
public class FirmAndUserEntitlementService {

    private static final Set<String> ISOLATED_INTERNAL_ROLES =
            Set.of("MFE_ADMIN_BIZ", "MFE_ADMIN_GIDA", "IT_SUPPORT_RO");

    private static final Map<String, Set<String>> EEMS_GROUP_MODULES = Map.of(
            "debt_issuance_ext", Set.of(
                    "Issuance_Mgmt", "Trade_Settlement_Mgmt", "Payments", "Ledger", "Reports", "Dashboards"
            ),
            "external_portal_access", Set.of("Reports", "Dashboards")
    );

    private final JdbcClient jdbcClient;
    private final UserFirmDirectoryService directoryService;
    private final EemsPayloadProvider eemsPayloadProvider;
    private final AuditLogService auditLogService;
    private final RegionEvaluationService regionEvaluationService;
    private final ObjectMapper objectMapper;

    public FirmAndUserEntitlementService(
            JdbcClient jdbcClient,
            UserFirmDirectoryService directoryService,
            EemsPayloadProvider eemsPayloadProvider,
            AuditLogService auditLogService,
            RegionEvaluationService regionEvaluationService,
            ObjectMapper objectMapper
    ) {
        this.jdbcClient = jdbcClient;
        this.directoryService = directoryService;
        this.eemsPayloadProvider = eemsPayloadProvider;
        this.auditLogService = auditLogService;
        this.regionEvaluationService = regionEvaluationService;
        this.objectMapper = objectMapper;
    }

    // ==================== FIRM SETTINGS ====================

    public AdminDtos.FirmSummaryDto getFirmSettings(IasUserPrincipal caller, String firmId) {
        authorizeFirmRead(caller, firmId);
        return loadFirmOrThrow(firmId);
    }

    @Transactional
    public AdminDtos.FirmSummaryDto updateFirmSettings(
            IasUserPrincipal caller,
            String firmId,
            AdminDtos.UpdateFirmSettingsRequest request
    ) {
        requireGidaAdmin(caller);
        loadFirmOrThrow(firmId);
        if (request == null || request.makerCheckerEnabled() == null) {
            throw AdminProblemException.badRequest(
                    "missing-maker-checker-flag",
                    "Field 'makerCheckerEnabled' is required"
            );
        }

        Instant now = Instant.now();
        jdbcClient.sql("""
                UPDATE firm_settings
                SET maker_checker_enabled = :enabled,
                    updated_by = :updatedBy,
                    updated_at = :updatedAt
                WHERE firm_id = :firmId
                """)
                .param("enabled", request.makerCheckerEnabled())
                .param("updatedBy", caller.loginId())
                .param("updatedAt", Timestamp.from(now))
                .param("firmId", firmId)
                .update();

        auditLogService.logAdminAction(
                caller,
                "UPDATE_FIRM_SETTINGS",
                firmId,
                firmId,
                Map.of("makerCheckerEnabled", request.makerCheckerEnabled())
        );

        return loadFirmOrThrow(firmId);
    }

    // ==================== FIRM ENTITLEMENT CEILINGS ====================

    public AdminDtos.FirmEntitlementsResponse getFirmEntitlements(IasUserPrincipal caller, String firmId) {
        authorizeFirmRead(caller, firmId);
        AdminDtos.FirmSummaryDto firm = loadFirmOrThrow(firmId);
        List<String> eemsCeilingCodes = computeEemsCeilingCodesForGroup(firm.eemsGroup());

        List<FirmEntitlementRow> rows = jdbcClient.sql("""
                SELECT fe.entitlement_id, ed.code, fe.is_active, fe.status, fe.maker_id
                FROM firm_entitlements fe
                JOIN entitlement_definitions ed ON ed.entitlement_id = fe.entitlement_id
                WHERE fe.firm_id = :firmId
                ORDER BY ed.code
                """)
                .param("firmId", firmId)
                .query((rs, rowNum) -> new FirmEntitlementRow(
                        rs.getString("entitlement_id"),
                        rs.getString("code"),
                        rs.getBoolean("is_active"),
                        rs.getString("status"),
                        rs.getString("maker_id")
                ))
                .list();

        List<String> active = new ArrayList<>();
        List<String> pendingAdditions = new ArrayList<>();
        List<String> pendingRemovals = new ArrayList<>();
        String pendingMakerId = null;

        for (FirmEntitlementRow row : rows) {
            if ("ACTIVE".equals(row.status()) && row.isActive()) {
                active.add(row.code());
            } else if ("PENDING_APPROVAL".equals(row.status()) && row.isActive()) {
                pendingAdditions.add(row.code());
                pendingMakerId = row.makerId();
            } else if ("PENDING_APPROVAL".equals(row.status()) && !row.isActive()) {
                // Remains effectively active until checker approves removal
                active.add(row.code());
                pendingRemovals.add(row.code());
                pendingMakerId = row.makerId();
            }
        }

        return new AdminDtos.FirmEntitlementsResponse(
                firm.firmId(),
                firm.firmName(),
                firm.region(),
                firm.eemsGroup(),
                firm.makerCheckerEnabled(),
                eemsCeilingCodes,
                active,
                pendingAdditions,
                pendingRemovals,
                pendingMakerId
        );
    }

    @Transactional
    public AdminDtos.FirmEntitlementsResponse updateFirmEntitlements(
            IasUserPrincipal caller,
            String firmId,
            AdminDtos.UpdateEntitlementsRequest request
    ) {
        requireGidaAdmin(caller);
        AdminDtos.FirmSummaryDto firm = loadFirmOrThrow(firmId);
        List<String> requestedCodes = normalizeCodes(request != null ? request.entitlementCodes() : List.of());

        Set<String> allowedEemsCeiling = new LinkedHashSet<>(computeEemsCeilingCodesForGroup(firm.eemsGroup()));
        Map<String, String> defIdByCode = loadActiveEntitlementIdByCode();

        for (String code : requestedCodes) {
            if (!defIdByCode.containsKey(code)) {
                throw AdminProblemException.badRequest(
                        "unknown-entitlement-code",
                        "Entitlement code '" + code + "' is not an active canonical capability in entitlement_definitions"
                );
            }
            if (!allowedEemsCeiling.contains(code)) {
                throw AdminProblemException.badRequest(
                        "exceeds-eems-group-ceiling",
                        "Entitlement '" + code + "' exceeds EEMS Group '" + firm.eemsGroup() + "' MFE-delegable ceiling",
                        Map.of("firmId", firmId, "eemsGroup", firm.eemsGroup(), "offendingCode", code)
                );
            }
        }

        Set<String> requestedSet = new LinkedHashSet<>(requestedCodes);
        List<FirmEntitlementRow> currentRows = jdbcClient.sql("""
                SELECT fe.entitlement_id, ed.code, fe.is_active, fe.status, fe.maker_id
                FROM firm_entitlements fe
                JOIN entitlement_definitions ed ON ed.entitlement_id = fe.entitlement_id
                WHERE fe.firm_id = :firmId
                """)
                .param("firmId", firmId)
                .query((rs, rowNum) -> new FirmEntitlementRow(
                        rs.getString("entitlement_id"),
                        rs.getString("code"),
                        rs.getBoolean("is_active"),
                        rs.getString("status"),
                        rs.getString("maker_id")
                ))
                .list();

        Map<String, FirmEntitlementRow> currentByCode = new LinkedHashMap<>();
        for (FirmEntitlementRow r : currentRows) {
            currentByCode.put(r.code(), r);
        }

        // Handle removals or cancellations of previous pending additions
        for (FirmEntitlementRow existing : currentRows) {
            if (!requestedSet.contains(existing.code())) {
                if ("PENDING_APPROVAL".equals(existing.status()) && existing.isActive()) {
                    // Cancel unapproved pending addition
                    jdbcClient.sql("DELETE FROM firm_entitlements WHERE firm_id = :firmId AND entitlement_id = :entId")
                            .param("firmId", firmId)
                            .param("entId", existing.entitlementId())
                            .update();
                } else if (("ACTIVE".equals(existing.status()) && existing.isActive())
                        || ("PENDING_APPROVAL".equals(existing.status()) && !existing.isActive())) {
                    // Stage removal in PENDING_APPROVAL (stays effective until checker approves)
                    jdbcClient.sql("""
                            UPDATE firm_entitlements
                            SET is_active = false,
                                status = 'PENDING_APPROVAL',
                                maker_id = :makerId,
                                checker_id = NULL
                            WHERE firm_id = :firmId AND entitlement_id = :entId
                            """)
                            .param("makerId", caller.loginId())
                            .param("firmId", firmId)
                            .param("entId", existing.entitlementId())
                            .update();
                }
            }
        }

        // Handle additions or restorations
        for (String code : requestedSet) {
            String entId = defIdByCode.get(code);
            FirmEntitlementRow existing = currentByCode.get(code);
            if (existing == null) {
                jdbcClient.sql("""
                        INSERT INTO firm_entitlements
                            (firm_id, entitlement_id, is_active, status, maker_id, checker_id)
                        VALUES
                            (:firmId, :entId, true, 'PENDING_APPROVAL', :makerId, NULL)
                        """)
                        .param("firmId", firmId)
                        .param("entId", entId)
                        .param("makerId", caller.loginId())
                        .update();
            } else if ("PENDING_APPROVAL".equals(existing.status()) && !existing.isActive()) {
                // Restore previously staged removal back to ACTIVE
                jdbcClient.sql("""
                        UPDATE firm_entitlements
                        SET is_active = true, status = 'ACTIVE'
                        WHERE firm_id = :firmId AND entitlement_id = :entId
                        """)
                        .param("firmId", firmId)
                        .param("entId", entId)
                        .update();
            } else if (!existing.isActive() && "ACTIVE".equals(existing.status())) {
                jdbcClient.sql("""
                        UPDATE firm_entitlements
                        SET is_active = true,
                            status = 'PENDING_APPROVAL',
                            maker_id = :makerId,
                            checker_id = NULL
                        WHERE firm_id = :firmId AND entitlement_id = :entId
                        """)
                        .param("makerId", caller.loginId())
                        .param("firmId", firmId)
                        .param("entId", entId)
                        .update();
            }
        }

        auditLogService.logAdminAction(
                caller,
                "SUBMIT_FIRM_ENTITLEMENTS",
                "FIRM_ENT:" + firmId,
                firmId,
                Map.of("requestedEntitlements", requestedCodes, "status", "PENDING_APPROVAL")
        );

        return getFirmEntitlements(caller, firmId);
    }

    // ==================== USER FINE-GRAINED ENTITLEMENTS ====================

    public AdminDtos.UserEntitlementsResponse getUserEntitlements(IasUserPrincipal caller, String userId) {
        AdminDtos.UserDirectoryRecord user = directoryService.findUserRecord(userId)
                .orElseThrow(() -> AdminProblemException.notFound("user-not-found", "User '" + userId + "' was not found"));

        authorizeUserEntitlementRead(caller, user);

        AdminDtos.UserSearchResultDto enriched = directoryService.enrichUser(user);
        EemsPayload eems = eemsPayloadProvider.fetch("IAS", user.loginId());
        boolean makerCheckerRequired = true;
        List<String> assignableCodes;

        if ("External".equalsIgnoreCase(user.userType())) {
            AdminDtos.FirmSummaryDto firm = loadFirmOrThrow(user.externalFirm());
            makerCheckerRequired = firm.makerCheckerEnabled();
            assignableCodes = loadEffectiveFirmEntitlementCodes(firm.firmId());
        } else {
            assignableCodes = computeInternalAssignableCodes(eems);
        }

        String pendingMakerId = jdbcClient.sql("""
                SELECT maker_id
                FROM user_entitlements
                WHERE user_id = :userId
                  AND status IN ('PENDING_APPROVAL', 'PENDING_REVOKE')
                FETCH FIRST 1 ROWS ONLY
                """)
                .param("userId", user.loginId())
                .query(String.class)
                .optional()
                .orElse(null);

        return new AdminDtos.UserEntitlementsResponse(
                user.loginId(),
                user.firstName(),
                user.lastName(),
                user.email(),
                user.userType(),
                user.externalFirm(),
                user.region(),
                user.role(),
                enriched.isDisabled(),
                makerCheckerRequired,
                assignableCodes,
                enriched.currentEntitlements(),
                enriched.pendingEntitlements(),
                enriched.pendingRemovals(),
                pendingMakerId,
                enriched.eemsGroups(),
                eems.entitlements()
        );
    }

    @Transactional
    public AdminDtos.UserEntitlementsResponse updateUserEntitlements(
            IasUserPrincipal caller,
            String userId,
            AdminDtos.UpdateEntitlementsRequest request
    ) {
        AdminDtos.UserDirectoryRecord user = directoryService.findUserRecord(userId)
                .orElseThrow(() -> AdminProblemException.notFound("user-not-found", "User '" + userId + "' was not found"));

        List<String> requestedCodes = normalizeCodes(request != null ? request.entitlementCodes() : List.of());
        Map<String, String> defIdByCode = loadActiveEntitlementIdByCode();
        for (String code : requestedCodes) {
            if (!defIdByCode.containsKey(code)) {
                throw AdminProblemException.badRequest(
                        "unknown-entitlement-code",
                        "Entitlement code '" + code + "' does not exist in active entitlement_definitions"
                );
            }
        }

        String callerRole = caller.role() == null ? "" : caller.role().toUpperCase(Locale.ROOT);
        boolean immediateActivation;
        String targetFirmId;

        if ("MFE_ADMIN_GIDA".equals(callerRole)) {
            if (!"Internal".equalsIgnoreCase(user.userType())) {
                throw AdminProblemException.forbidden(
                        "gida-internal-users-only",
                        "MFE_ADMIN_GIDA assigns fine-grained user_entitlements strictly to Internal users; External firm users are managed by MFE_ADMIN_EXT"
                );
            }
            if (user.role() != null && ISOLATED_INTERNAL_ROLES.contains(user.role().toUpperCase(Locale.ROOT))) {
                throw AdminProblemException.badRequest(
                        "sod-admin-isolation",
                        "Cannot grant transactional workflow entitlements to isolated admin/support role " + user.role()
                );
            }
            Set<String> allowedInternal = new LinkedHashSet<>(computeInternalAssignableCodes(user));
            for (String code : requestedCodes) {
                if (!allowedInternal.contains(code)) {
                    throw AdminProblemException.badRequest(
                            "missing-eems-module-for-user",
                            "Internal user '" + userId + "' does not hold the EEMS module required for '" + code + "'"
                    );
                }
            }
            immediateActivation = false; // Mandatory SOD-02 for MFE_ADMIN_GIDA
            targetFirmId = null;
        } else if ("MFE_ADMIN_EXT".equals(callerRole)) {
            if (!"External".equalsIgnoreCase(user.userType())
                    || caller.externalFirm() == null
                    || !caller.externalFirm().equalsIgnoreCase(user.externalFirm())) {
                throw AdminProblemException.forbidden(
                        "cross-firm-access-denied",
                        "MFE_ADMIN_EXT can manage user_entitlements strictly for users in own firm '" + caller.externalFirm() + "'"
                );
            }
            targetFirmId = caller.externalFirm();
            AdminDtos.FirmSummaryDto firm = loadFirmOrThrow(targetFirmId);
            Set<String> activeFirmCeiling = new LinkedHashSet<>(loadEffectiveFirmEntitlementCodes(targetFirmId));

            for (String code : requestedCodes) {
                if (!activeFirmCeiling.contains(code)) {
                    throw AdminProblemException.badRequest(
                            "exceeds-firm-entitlement-ceiling",
                            "Entitlement '" + code + "' is not active in firm_entitlements ceiling for firm '" + targetFirmId + "'",
                            Map.of("firmId", targetFirmId, "offendingCode", code, "firmCeiling", activeFirmCeiling)
                    );
                }
            }
            immediateActivation = !firm.makerCheckerEnabled();
        } else {
            throw AdminProblemException.forbidden(
                    "role-not-authorized",
                    "Role '" + callerRole + "' is not authorized to assign user_entitlements"
            );
        }

        if (immediateActivation) {
            jdbcClient.sql("DELETE FROM user_entitlements WHERE user_id = :userId")
                    .param("userId", user.loginId())
                    .update();

            for (String code : requestedCodes) {
                jdbcClient.sql("""
                        INSERT INTO user_entitlements
                            (user_id, firm_id, entitlement_id, status, maker_id, checker_id)
                        VALUES
                            (:userId, :firmId, :entId, 'ACTIVE', :actorId, :actorId)
                        """)
                        .param("userId", user.loginId())
                        .param("firmId", targetFirmId)
                        .param("entId", defIdByCode.get(code))
                        .param("actorId", caller.loginId())
                        .update();
            }

            auditLogService.logAdminAction(
                    caller,
                    "ASSIGN_USER_ENTITLEMENTS",
                    "USER_ENT:" + user.loginId(),
                    targetFirmId,
                    Map.of("userId", user.loginId(), "entitlements", requestedCodes, "status", "ACTIVE")
            );
        } else {
            stagePendingUserEntitlements(caller.loginId(), user.loginId(), targetFirmId, requestedCodes, defIdByCode);
            auditLogService.logAdminAction(
                    caller,
                    "SUBMIT_USER_ENTITLEMENTS",
                    "USER_ENT:" + user.loginId(),
                    targetFirmId,
                    Map.of("userId", user.loginId(), "entitlements", requestedCodes, "status", "PENDING_APPROVAL")
            );
        }

        return getUserEntitlements(caller, user.loginId());
    }

    // ==================== DATA GROUP ASSIGNMENTS & SUBSETTING ====================

    public List<AdminDtos.DataGroupAssignmentDto> listAssignments(
            IasUserPrincipal caller,
            String firmIdFilter,
            String userIdFilter
    ) {
        String callerRole = caller.role() == null ? "" : caller.role().toUpperCase(Locale.ROOT);
        if ("MFE_ADMIN_EXT".equals(callerRole)) {
            firmIdFilter = caller.externalFirm();
        } else if (!Set.of("MFE_ADMIN_GIDA", "MFE_ADMIN_BIZ", "IT_SUPPORT_RO").contains(callerRole)) {
            throw AdminProblemException.forbidden("role-not-authorized", "Not authorized to view assignments");
        }

        List<AdminDtos.DataGroupAssignmentDto> all = jdbcClient.sql("""
                SELECT a.id, a.target_type, a.user_id, a.external_firm, a.data_group_id,
                       g.name AS data_group_name, a.subset_item_ids_json, a.assigned_by_role,
                       a.status, a.maker_id, a.checker_id
                FROM mfe_user_data_group_assignments a
                JOIN mfe_data_groups g ON g.id = a.data_group_id
                WHERE g.is_active = true
                ORDER BY a.target_type, a.external_firm, a.user_id, a.id
                """)
                .query((rs, rowNum) -> new AdminDtos.DataGroupAssignmentDto(
                        rs.getString("id"),
                        rs.getString("target_type"),
                        rs.getString("user_id"),
                        rs.getString("external_firm"),
                        rs.getString("data_group_id"),
                        rs.getString("data_group_name"),
                        parseSubsetJson(rs.getString("subset_item_ids_json")),
                        rs.getString("assigned_by_role"),
                        rs.getString("status"),
                        rs.getString("maker_id"),
                        rs.getString("checker_id")
                ))
                .list();

        String finalFirm = firmIdFilter;
        return all.stream()
                .filter(a -> finalFirm == null || finalFirm.isBlank()
                        || (a.externalFirm() != null && finalFirm.equalsIgnoreCase(a.externalFirm())))
                .filter(a -> userIdFilter == null || userIdFilter.isBlank()
                        || (a.userId() != null && userIdFilter.equalsIgnoreCase(a.userId())))
                .toList();
    }

    @Transactional
    public AdminDtos.DataGroupAssignmentDto assignDataGroup(
            IasUserPrincipal caller,
            AdminDtos.DataGroupAssignmentRequest request
    ) {
        if (request == null || request.dataGroupId() == null || request.dataGroupId().isBlank()) {
            throw AdminProblemException.badRequest("missing-data-group-id", "Field 'dataGroupId' is required");
        }

        GroupMeta group = jdbcClient.sql("""
                SELECT id, name, data_scope, is_reusable, target_firm_id, status, is_active
                FROM mfe_data_groups
                WHERE id = :id
                """)
                .param("id", request.dataGroupId().trim())
                .query((rs, rowNum) -> {
                    String rawScope = rs.getString("data_scope");
                    return new GroupMeta(
                            rs.getString("id"),
                            rs.getString("name"),
                            (rawScope == null || rawScope.isBlank())
                                    ? DataGroupScope.ALL
                                    : DataGroupScope.fromString(rawScope),
                            rs.getBoolean("is_reusable"),
                            rs.getString("target_firm_id"),
                            rs.getString("status"),
                            rs.getBoolean("is_active")
                    );
                })
                .optional()
                .orElseThrow(() -> AdminProblemException.notFound(
                        "data-group-not-found",
                        "Data Group '" + request.dataGroupId() + "' was not found"
                ));

        if (!group.isActive() || !"ACTIVE".equals(group.status())) {
            throw AdminProblemException.badRequest(
                    "data-group-not-approved",
                    "Only ACTIVE approved Data Groups can be assigned (current status: " + group.status() + ")"
            );
        }

        String callerRole = caller.role() == null ? "" : caller.role().toUpperCase(Locale.ROOT);
        String targetType = (request.targetType() == null || request.targetType().isBlank())
                ? "USER"
                : request.targetType().trim().toUpperCase(Locale.ROOT);

        if ("MFE_ADMIN_GIDA".equals(callerRole)) {
            return assignByGida(caller, request, group, targetType);
        } else if ("MFE_ADMIN_EXT".equals(callerRole)) {
            return assignSubsetByExtAdmin(caller, request, group);
        } else {
            throw AdminProblemException.forbidden(
                    "role-not-authorized",
                    "Only MFE_ADMIN_GIDA and MFE_ADMIN_EXT can assign Data Groups"
            );
        }
    }

    // ==================== PROACTIVE USER DISABLEMENT ====================

    @Transactional
    public AdminDtos.DisableUserResponse disableFirmUser(IasUserPrincipal caller, String userId) {
        if (!"MFE_ADMIN_EXT".equalsIgnoreCase(caller.role())) {
            throw AdminProblemException.forbidden(
                    "ext-admin-required",
                    "Only MFE_ADMIN_EXT can proactively disable firm users from IAS portal access"
            );
        }
        if (caller.loginId().equalsIgnoreCase(userId)) {
            throw AdminProblemException.badRequest(
                    "cannot-self-disable",
                    "MFE_ADMIN_EXT cannot disable their own active session account"
            );
        }

        AdminDtos.UserDirectoryRecord targetUser = directoryService.findUserRecord(userId)
                .orElseThrow(() -> AdminProblemException.notFound("user-not-found", "User '" + userId + "' was not found"));

        if (!"External".equalsIgnoreCase(targetUser.userType())
                || caller.externalFirm() == null
                || !caller.externalFirm().equalsIgnoreCase(targetUser.externalFirm())) {
            throw AdminProblemException.forbidden(
                    "cross-firm-disable-denied",
                    "MFE_ADMIN_EXT can disable only users belonging to own firm '" + caller.externalFirm() + "'"
            );
        }

        Instant now = Instant.now();
        Integer exists = jdbcClient.sql("SELECT COUNT(*) FROM mfe_user_access_status WHERE user_id = :userId")
                .param("userId", targetUser.loginId())
                .query(Integer.class)
                .single();

        if (exists != null && exists > 0) {
            jdbcClient.sql("""
                    UPDATE mfe_user_access_status
                    SET is_disabled = true,
                        disabled_by = :disabledBy,
                        disabled_at = :disabledAt
                    WHERE user_id = :userId
                    """)
                    .param("disabledBy", caller.loginId())
                    .param("disabledAt", Timestamp.from(now))
                    .param("userId", targetUser.loginId())
                    .update();
        } else {
            jdbcClient.sql("""
                    INSERT INTO mfe_user_access_status (user_id, external_firm, is_disabled, disabled_by, disabled_at)
                    VALUES (:userId, :firm, true, :disabledBy, :disabledAt)
                    """)
                    .param("userId", targetUser.loginId())
                    .param("firm", targetUser.externalFirm())
                    .param("disabledBy", caller.loginId())
                    .param("disabledAt", Timestamp.from(now))
                    .update();
        }

        auditLogService.logAdminAction(
                caller,
                "DISABLE_FIRM_USER",
                targetUser.loginId(),
                targetUser.externalFirm(),
                Map.of("userId", targetUser.loginId(), "isDisabled", true, "reason", "PROACTIVE_FIRM_OFFBOARDING_STEP1")
        );

        return new AdminDtos.DisableUserResponse(
                targetUser.loginId(),
                targetUser.externalFirm(),
                true,
                caller.loginId(),
                now
        );
    }

    // ==================== INTERNAL HELPERS ====================

    private AdminDtos.DataGroupAssignmentDto assignByGida(
            IasUserPrincipal caller,
            AdminDtos.DataGroupAssignmentRequest request,
            GroupMeta group,
            String targetType
    ) {
        String targetUserId = null;
        String targetFirmId;

        String scopedFirmId = (!group.isReusable()
                && group.targetFirmId() != null
                && !group.targetFirmId().isBlank())
                ? group.targetFirmId().trim()
                : null;

        if ("FIRM".equals(targetType)) {
            if (request.externalFirm() == null || request.externalFirm().isBlank()) {
                throw AdminProblemException.badRequest("missing-external-firm", "Field 'externalFirm' is required for FIRM assignment");
            }
            AdminDtos.FirmSummaryDto firm = loadFirmOrThrow(request.externalFirm().trim());
            targetFirmId = firm.firmId();
            if (scopedFirmId != null && !scopedFirmId.equalsIgnoreCase(targetFirmId)) {
                throw AdminProblemException.badRequest(
                        "firm-specific-data-group-mismatch",
                        "Data Group '" + group.id() + "' is scoped specifically to Client firm '"
                                + scopedFirmId + "' and cannot be assigned to firm '" + targetFirmId + "'"
                );
            }
            AdminDtos.DataGroupVisibilityPolicyDto firmPolicy =
                    regionEvaluationService.evaluatePolicyForFirm(targetFirmId);
            if (!regionEvaluationService.isScopeCompatibleWithPolicy(group.dataScope(), firmPolicy)) {
                throw AdminProblemException.badRequest(
                        "data-group-scope-hidden-for-region",
                        "Data Group '" + group.id() + "' (scope: " + group.dataScope().name()
                                + ") cannot be assigned to firm '" + targetFirmId + "' in region '"
                                + firmPolicy.region() + "' (visible types: " + firmPolicy.visibleStaticDataTypes() + ")"
                );
            }
        } else if ("USER".equals(targetType)) {
            if (request.userId() == null || request.userId().isBlank()) {
                throw AdminProblemException.badRequest("missing-user-id", "Field 'userId' is required for USER assignment");
            }
            AdminDtos.UserDirectoryRecord user = directoryService.findUserRecord(request.userId().trim())
                    .orElseThrow(() -> AdminProblemException.notFound("user-not-found", "User '" + request.userId() + "' was not found"));
            targetUserId = user.loginId();
            targetFirmId = user.externalFirm();
            if (scopedFirmId != null && (targetFirmId == null || !scopedFirmId.equalsIgnoreCase(targetFirmId))) {
                throw AdminProblemException.badRequest(
                        "firm-specific-data-group-mismatch",
                        "Data Group '" + group.id() + "' is scoped specifically to Client firm '"
                                + scopedFirmId + "' and cannot be assigned to user '" + targetUserId + "'"
                );
            }
            AdminDtos.DataGroupVisibilityPolicyDto userPolicy =
                    regionEvaluationService.evaluatePolicyForUser(user);
            if (!regionEvaluationService.isScopeCompatibleWithPolicy(group.dataScope(), userPolicy)) {
                throw AdminProblemException.badRequest(
                        "data-group-scope-hidden-for-region",
                        "Data Group '" + group.id() + "' (scope: " + group.dataScope().name()
                                + ") cannot be assigned to " + userPolicy.userType() + " user '" + targetUserId
                                + "' in region '" + userPolicy.region()
                                + "' (visible types: " + userPolicy.visibleStaticDataTypes() + ")"
                );
            }
        } else {
            throw AdminProblemException.badRequest("invalid-target-type", "targetType must be FIRM or USER");
        }

        String assignmentId = "ASN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        jdbcClient.sql("""
                INSERT INTO mfe_user_data_group_assignments
                    (id, target_type, user_id, external_firm, data_group_id, subset_item_ids_json, assigned_by_role, status, maker_id, checker_id)
                VALUES
                    (:id, :targetType, :userId, :externalFirm, :dataGroupId, NULL, 'MFE_ADMIN_GIDA', 'PENDING_APPROVAL', :makerId, NULL)
                """)
                .param("id", assignmentId)
                .param("targetType", targetType)
                .param("userId", targetUserId)
                .param("externalFirm", targetFirmId)
                .param("dataGroupId", group.id())
                .param("makerId", caller.loginId())
                .update();

        auditLogService.logAdminAction(
                caller,
                "SUBMIT_DATA_GROUP_ASSIGNMENT",
                assignmentId,
                targetFirmId,
                Map.of(
                        "targetType", targetType,
                        "userId", targetUserId != null ? targetUserId : "",
                        "externalFirm", targetFirmId != null ? targetFirmId : "",
                        "dataGroupId", group.id(),
                        "assignedByRole", "MFE_ADMIN_GIDA",
                        "status", "PENDING_APPROVAL"
                )
        );

        return new AdminDtos.DataGroupAssignmentDto(
                assignmentId,
                targetType,
                targetUserId,
                targetFirmId,
                group.id(),
                group.name(),
                List.of(),
                "MFE_ADMIN_GIDA",
                "PENDING_APPROVAL",
                caller.loginId(),
                null
        );
    }

    private AdminDtos.DataGroupAssignmentDto assignSubsetByExtAdmin(
            IasUserPrincipal caller,
            AdminDtos.DataGroupAssignmentRequest request,
            GroupMeta group
    ) {
        String callerFirm = caller.externalFirm();
        if (request.userId() == null || request.userId().isBlank()) {
            throw AdminProblemException.badRequest("missing-user-id", "Field 'userId' is required for firm user subset assignment");
        }

        AdminDtos.UserDirectoryRecord targetUser = directoryService.findUserRecord(request.userId().trim())
                .orElseThrow(() -> AdminProblemException.notFound("user-not-found", "User '" + request.userId() + "' was not found"));

        if (!"External".equalsIgnoreCase(targetUser.userType())
                || callerFirm == null
                || !callerFirm.equalsIgnoreCase(targetUser.externalFirm())) {
            throw AdminProblemException.forbidden(
                    "cross-firm-assignment-denied",
                    "MFE_ADMIN_EXT can assign Data Group subsets strictly to users in own firm '" + callerFirm + "'"
            );
        }

        Integer firmHoldsGroup = jdbcClient.sql("""
                SELECT COUNT(*)
                FROM mfe_user_data_group_assignments
                WHERE target_type = 'FIRM'
                  AND external_firm = :firmId
                  AND data_group_id = :dataGroupId
                  AND status = 'ACTIVE'
                """)
                .param("firmId", callerFirm)
                .param("dataGroupId", group.id())
                .query(Integer.class)
                .single();

        if (firmHoldsGroup == null || firmHoldsGroup == 0) {
            throw AdminProblemException.forbidden(
                    "data-group-not-assigned-to-firm",
                    "Data Group '" + group.id() + "' is not assigned to firm '" + callerFirm + "'"
            );
        }

        AdminDtos.DataGroupVisibilityPolicyDto firmPolicy =
                regionEvaluationService.evaluatePolicyForFirm(callerFirm);

        Map<String, String> itemTypeByStaticId = new LinkedHashMap<>();
        jdbcClient.sql("""
                SELECT static_data_id, static_data_type
                FROM mfe_data_group_items
                WHERE data_group_id = :dataGroupId
                """)
                .param("dataGroupId", group.id())
                .query((rs, rowNum) -> Map.entry(
                        rs.getString("static_data_id"),
                        rs.getString("static_data_type")
                ))
                .list()
                .forEach(e -> itemTypeByStaticId.put(e.getKey(), e.getValue()));

        List<String> subsetIds = request.subsetItemIds() == null
                ? itemTypeByStaticId.entrySet().stream()
                        .filter(e -> regionEvaluationService.isStaticDataTypeVisible(e.getValue(), firmPolicy))
                        .map(Map.Entry::getKey)
                        .toList()
                : request.subsetItemIds().stream().map(String::trim).filter(s -> !s.isEmpty()).distinct().toList();

        if (subsetIds.isEmpty()) {
            throw AdminProblemException.badRequest(
                    "empty-subset-items",
                    "At least one static data item must be selected when assigning a Data Group subset"
            );
        }
        for (String itemId : subsetIds) {
            String itemType = itemTypeByStaticId.get(itemId);
            if (itemType == null) {
                throw AdminProblemException.badRequest(
                        "invalid-subset-item",
                        "Item '" + itemId + "' is not part of Data Group '" + group.id() + "'"
                );
            }
            if (!regionEvaluationService.isStaticDataTypeVisible(itemType, firmPolicy)) {
                throw AdminProblemException.badRequest(
                        "subset-item-hidden-for-region",
                        "Item '" + itemId + "' of type '" + itemType
                                + "' is not enabled for firm '" + callerFirm + "' in region '"
                                + firmPolicy.region() + "'"
                );
            }
        }

        AdminDtos.FirmSummaryDto firm = loadFirmOrThrow(callerFirm);
        boolean immediate = !firm.makerCheckerEnabled();
        String status = immediate ? "ACTIVE" : "PENDING_APPROVAL";
        String checkerId = immediate ? caller.loginId() : null;
        String subsetJson = objectMapper.writeValueAsString(subsetIds);

        if (immediate) {
            jdbcClient.sql("""
                    DELETE FROM mfe_user_data_group_assignments
                    WHERE target_type = 'USER'
                      AND user_id = :userId
                      AND data_group_id = :dataGroupId
                    """)
                    .param("userId", targetUser.loginId())
                    .param("dataGroupId", group.id())
                    .update();
        }

        String assignmentId = "ASN-SUB-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        jdbcClient.sql("""
                INSERT INTO mfe_user_data_group_assignments
                    (id, target_type, user_id, external_firm, data_group_id, subset_item_ids_json, assigned_by_role, status, maker_id, checker_id)
                VALUES
                    (:id, 'USER', :userId, :firmId, :dataGroupId, :subsetJson, 'MFE_ADMIN_EXT', :status, :makerId, :checkerId)
                """)
                .param("id", assignmentId)
                .param("userId", targetUser.loginId())
                .param("firmId", callerFirm)
                .param("dataGroupId", group.id())
                .param("subsetJson", subsetJson)
                .param("status", status)
                .param("makerId", caller.loginId())
                .param("checkerId", checkerId)
                .update();

        auditLogService.logAdminAction(
                caller,
                immediate ? "ASSIGN_DG_SUBSET_ACTIVE" : "SUBMIT_DATA_GROUP_SUBSET",
                assignmentId,
                callerFirm,
                Map.of(
                        "userId", targetUser.loginId(),
                        "dataGroupId", group.id(),
                        "subsetItemIds", subsetIds,
                        "assignedByRole", "MFE_ADMIN_EXT",
                        "status", status
                )
        );

        return new AdminDtos.DataGroupAssignmentDto(
                assignmentId,
                "USER",
                targetUser.loginId(),
                callerFirm,
                group.id(),
                group.name(),
                subsetIds,
                "MFE_ADMIN_EXT",
                status,
                caller.loginId(),
                checkerId
        );
    }

    private void stagePendingUserEntitlements(
            String makerId,
            String userId,
            String firmId,
            List<String> requestedCodes,
            Map<String, String> defIdByCode
    ) {
        Set<String> requestedSet = new LinkedHashSet<>(requestedCodes);
        List<UserEntitlementRow> existingRows = jdbcClient.sql("""
                SELECT ue.entitlement_id, ed.code, ue.status
                FROM user_entitlements ue
                JOIN entitlement_definitions ed ON ed.entitlement_id = ue.entitlement_id
                WHERE ue.user_id = :userId
                """)
                .param("userId", userId)
                .query((rs, rowNum) -> new UserEntitlementRow(
                        rs.getString("entitlement_id"),
                        rs.getString("code"),
                        rs.getString("status")
                ))
                .list();

        Map<String, UserEntitlementRow> existingByCode = new LinkedHashMap<>();
        for (UserEntitlementRow r : existingRows) {
            existingByCode.put(r.code(), r);
        }

        for (UserEntitlementRow existing : existingRows) {
            if (!requestedSet.contains(existing.code())) {
                if ("PENDING_APPROVAL".equals(existing.status())) {
                    jdbcClient.sql("DELETE FROM user_entitlements WHERE user_id = :userId AND entitlement_id = :entId")
                            .param("userId", userId)
                            .param("entId", existing.entitlementId())
                            .update();
                } else if ("ACTIVE".equals(existing.status())) {
                    jdbcClient.sql("""
                            UPDATE user_entitlements
                            SET status = 'PENDING_REVOKE',
                                maker_id = :makerId,
                                checker_id = NULL
                            WHERE user_id = :userId AND entitlement_id = :entId
                            """)
                            .param("makerId", makerId)
                            .param("userId", userId)
                            .param("entId", existing.entitlementId())
                            .update();
                }
            }
        }

        for (String code : requestedSet) {
            UserEntitlementRow existing = existingByCode.get(code);
            if (existing == null) {
                jdbcClient.sql("""
                        INSERT INTO user_entitlements
                            (user_id, firm_id, entitlement_id, status, maker_id, checker_id)
                        VALUES
                            (:userId, :firmId, :entId, 'PENDING_APPROVAL', :makerId, NULL)
                        """)
                        .param("userId", userId)
                        .param("firmId", firmId)
                        .param("entId", defIdByCode.get(code))
                        .param("makerId", makerId)
                        .update();
            } else if ("PENDING_REVOKE".equals(existing.status())) {
                jdbcClient.sql("""
                        UPDATE user_entitlements
                        SET status = 'ACTIVE'
                        WHERE user_id = :userId AND entitlement_id = :entId
                        """)
                        .param("userId", userId)
                        .param("entId", existing.entitlementId())
                        .update();
            }
        }
    }

    public List<String> computeEemsCeilingCodesForGroup(String eemsGroup) {
        List<String> allowedActions = UserFirmDirectoryService.EEMS_GROUP_DELEGABLE_ACTIONS
                .getOrDefault(eemsGroup, List.of());
        Set<String> allowedModules = EEMS_GROUP_MODULES.getOrDefault(eemsGroup, Set.of());

        return directoryService.getEntitlementCatalog().entitlements().stream()
                .filter(d -> allowedModules.contains(d.workflowCode()))
                .filter(d -> d.action() != null && allowedActions.contains(d.action()))
                .map(AdminDtos.EntitlementDefinitionDto::code)
                .toList();
    }

    public List<String> computeInternalAssignableCodes(AdminDtos.UserDirectoryRecord user) {
        return computeInternalAssignableCodes(eemsPayloadProvider.fetch("IAS", user.loginId()));
    }

    private List<String> computeInternalAssignableCodes(EemsPayload eems) {
        Set<String> userModules = eems.entitlements().keySet();
        return directoryService.getEntitlementCatalog().entitlements().stream()
                .filter(d -> userModules.isEmpty() || userModules.contains(d.workflowCode()))
                .map(AdminDtos.EntitlementDefinitionDto::code)
                .toList();
    }

    public List<String> loadEffectiveFirmEntitlementCodes(String firmId) {
        return jdbcClient.sql("""
                SELECT ed.code
                FROM firm_entitlements fe
                JOIN entitlement_definitions ed ON ed.entitlement_id = fe.entitlement_id
                WHERE fe.firm_id = :firmId
                  AND ((fe.status = 'ACTIVE' AND fe.is_active = true)
                       OR (fe.status = 'PENDING_APPROVAL' AND fe.is_active = false))
                ORDER BY ed.code
                """)
                .param("firmId", firmId)
                .query(String.class)
                .list();
    }

    public AdminDtos.FirmSummaryDto loadFirmOrThrow(String firmId) {
        return jdbcClient.sql("""
                SELECT firm_id, firm_name, region, legal_entity_code, eems_group, maker_checker_enabled, is_active, updated_by, updated_at
                FROM firm_settings
                WHERE firm_id = :firmId
                """)
                .param("firmId", firmId)
                .query((rs, rowNum) -> {
                    Timestamp ts = rs.getTimestamp("updated_at");
                    String firmName = rs.getString("firm_name");
                    String legalEntityCode = rs.getString("legal_entity_code");
                    String derivedRegion = regionEvaluationService.deriveRegionFromLegalEntity(
                            legalEntityCode,
                            rs.getString("region")
                    );
                    return new AdminDtos.FirmSummaryDto(
                            rs.getString("firm_id"),
                            firmName,
                            firmName,
                            derivedRegion,
                            legalEntityCode,
                            rs.getString("eems_group"),
                            rs.getBoolean("maker_checker_enabled"),
                            rs.getBoolean("is_active"),
                            rs.getString("updated_by"),
                            ts != null ? ts.toInstant() : null
                    );
                })
                .optional()
                .orElseThrow(() -> AdminProblemException.notFound("firm-not-found", "Firm '" + firmId + "' was not found"));
    }

    private Map<String, String> loadActiveEntitlementIdByCode() {
        Map<String, String> map = new LinkedHashMap<>();
        jdbcClient.sql("""
                SELECT ed.code, ed.entitlement_id
                FROM entitlement_definitions ed
                JOIN workflows w ON w.workflow_id = ed.workflow_id
                WHERE ed.is_active = true AND w.is_active = true
                """)
                .query((rs, rowNum) -> Map.entry(rs.getString("code"), rs.getString("entitlement_id")))
                .list()
                .forEach(e -> map.put(e.getKey(), e.getValue()));
        return map;
    }

    List<String> parseSubsetJson(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        return objectMapper.readValue(json, new TypeReference<>() {});
    }

    private static List<String> normalizeCodes(List<String> raw) {
        if (raw == null) {
            return List.of();
        }
        return raw.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
    }

    private static void authorizeFirmRead(IasUserPrincipal caller, String firmId) {
        String role = caller.role() == null ? "" : caller.role().toUpperCase(Locale.ROOT);
        if ("MFE_ADMIN_EXT".equals(role)) {
            if (caller.externalFirm() == null || !caller.externalFirm().equalsIgnoreCase(firmId)) {
                throw AdminProblemException.forbidden(
                        "cross-firm-access-denied",
                        "MFE_ADMIN_EXT is strictly scoped to own firm '" + caller.externalFirm() + "'"
                );
            }
            return;
        }
        if (!"MFE_ADMIN_GIDA".equals(role) && !"IT_SUPPORT_RO".equals(role) && !"MFE_ADMIN_BIZ".equals(role)) {
            throw AdminProblemException.forbidden("role-not-authorized", "Role '" + role + "' cannot read firm settings");
        }
    }

    private static void authorizeUserEntitlementRead(IasUserPrincipal caller, AdminDtos.UserDirectoryRecord targetUser) {
        String role = caller.role() == null ? "" : caller.role().toUpperCase(Locale.ROOT);
        if ("MFE_ADMIN_EXT".equals(role)) {
            if (!"External".equalsIgnoreCase(targetUser.userType())
                    || caller.externalFirm() == null
                    || !caller.externalFirm().equalsIgnoreCase(targetUser.externalFirm())) {
                throw AdminProblemException.forbidden(
                        "cross-firm-access-denied",
                        "MFE_ADMIN_EXT can inspect only users belonging to own firm '" + caller.externalFirm() + "'"
                );
            }
            return;
        }
        if (!"MFE_ADMIN_GIDA".equals(role) && !"IT_SUPPORT_RO".equals(role)) {
            throw AdminProblemException.forbidden("role-not-authorized", "Role '" + role + "' cannot inspect user entitlements");
        }
    }

    private static void requireGidaAdmin(IasUserPrincipal caller) {
        if (!"MFE_ADMIN_GIDA".equalsIgnoreCase(caller.role())) {
            throw AdminProblemException.forbidden(
                    "gida-admin-required",
                    "Only MFE_ADMIN_GIDA is authorized for firm settings and firm entitlement ceiling administration"
            );
        }
    }

    private record FirmEntitlementRow(
            String entitlementId,
            String code,
            boolean isActive,
            String status,
            String makerId
    ) {
    }

    private record UserEntitlementRow(
            String entitlementId,
            String code,
            String status
    ) {
    }

    private record GroupMeta(
            String id,
            String name,
            DataGroupScope dataScope,
            boolean isReusable,
            String targetFirmId,
            String status,
            boolean isActive
    ) {
    }
}
