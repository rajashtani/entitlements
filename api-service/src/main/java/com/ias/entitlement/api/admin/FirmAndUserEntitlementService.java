package com.ias.entitlement.api.admin;

import com.ias.entitlement.api.eems.EemsPayloadProvider;
import com.ias.entitlement.api.entity.DataGroupAssignmentEntity;
import com.ias.entitlement.api.entity.EntitlementDefinitionEntity;
import com.ias.entitlement.api.entity.FirmEntitlementEntity;
import com.ias.entitlement.api.entity.FirmSettingsEntity;
import com.ias.entitlement.api.entity.UserAccessStatusEntity;
import com.ias.entitlement.api.entity.UserEntitlementEntity;
import com.ias.entitlement.api.repository.DataGroupAssignmentRepository;
import com.ias.entitlement.api.repository.DataGroupItemRepository;
import com.ias.entitlement.api.repository.DataGroupRepository;
import com.ias.entitlement.api.repository.DataGroupRepository.DataGroupSummary;
import com.ias.entitlement.api.repository.EntitlementDefinitionRepository;
import com.ias.entitlement.api.repository.FirmEntitlementRepository;
import com.ias.entitlement.api.repository.FirmEntitlementRepository.FirmEntitlementSummary;
import com.ias.entitlement.api.repository.FirmSettingsRepository;
import com.ias.entitlement.api.repository.UserAccessStatusRepository;
import com.ias.entitlement.api.repository.UserEntitlementRepository;
import com.ias.entitlement.api.repository.UserEntitlementRepository.UserEntitlementSummary;
import com.ias.entitlement.api.security.IasUserPrincipal;
import com.ias.entitlement.contract.EemsPayload;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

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

    private final FirmSettingsRepository firmSettingsRepository;
    private final FirmEntitlementRepository firmEntitlementRepository;
    private final UserEntitlementRepository userEntitlementRepository;
    private final EntitlementDefinitionRepository entitlementDefinitionRepository;
    private final DataGroupRepository dataGroupRepository;
    private final DataGroupItemRepository dataGroupItemRepository;
    private final DataGroupAssignmentRepository dataGroupAssignmentRepository;
    private final UserAccessStatusRepository userAccessStatusRepository;
    private final UserFirmDirectoryService directoryService;
    private final EemsPayloadProvider eemsPayloadProvider;
    private final AuditLogService auditLogService;
    private final RegionEvaluationService regionEvaluationService;
    private final ObjectMapper objectMapper;

    public FirmAndUserEntitlementService(
            FirmSettingsRepository firmSettingsRepository,
            FirmEntitlementRepository firmEntitlementRepository,
            UserEntitlementRepository userEntitlementRepository,
            EntitlementDefinitionRepository entitlementDefinitionRepository,
            DataGroupRepository dataGroupRepository,
            DataGroupItemRepository dataGroupItemRepository,
            DataGroupAssignmentRepository dataGroupAssignmentRepository,
            UserAccessStatusRepository userAccessStatusRepository,
            UserFirmDirectoryService directoryService,
            EemsPayloadProvider eemsPayloadProvider,
            AuditLogService auditLogService,
            RegionEvaluationService regionEvaluationService,
            ObjectMapper objectMapper
    ) {
        this.firmSettingsRepository = firmSettingsRepository;
        this.firmEntitlementRepository = firmEntitlementRepository;
        this.userEntitlementRepository = userEntitlementRepository;
        this.entitlementDefinitionRepository = entitlementDefinitionRepository;
        this.dataGroupRepository = dataGroupRepository;
        this.dataGroupItemRepository = dataGroupItemRepository;
        this.dataGroupAssignmentRepository = dataGroupAssignmentRepository;
        this.userAccessStatusRepository = userAccessStatusRepository;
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
        FirmSettingsEntity firm = firmSettingsRepository.findById(firmId)
                .orElseThrow(() -> AdminProblemException.notFound("firm-not-found", "Firm '" + firmId + "' was not found"));
        if (request == null || request.makerCheckerEnabled() == null) {
            throw AdminProblemException.badRequest(
                    "missing-maker-checker-flag",
                    "Field 'makerCheckerEnabled' is required"
            );
        }

        firm.setMakerCheckerEnabled(request.makerCheckerEnabled());
        firm.setUpdatedBy(caller.loginId());
        firm.setUpdatedAt(Instant.now());
        firmSettingsRepository.saveAndFlush(firm);

        auditLogService.logAdminAction(
                caller,
                "UPDATE_FIRM_SETTINGS",
                firmId,
                firmId,
                Map.of("makerCheckerEnabled", request.makerCheckerEnabled())
        );

        return regionEvaluationService.toFirmSummaryDto(firm);
    }

    // ==================== FIRM ENTITLEMENT CEILINGS ====================

    public AdminDtos.FirmEntitlementsResponse getFirmEntitlements(IasUserPrincipal caller, String firmId) {
        authorizeFirmRead(caller, firmId);
        AdminDtos.FirmSummaryDto firm = loadFirmOrThrow(firmId);
        List<String> eemsCeilingCodes = computeEemsCeilingCodesForGroup(firm.eemsGroup());
        List<FirmEntitlementSummary> rows = firmEntitlementRepository.findSummariesByFirmId(firmId);

        List<String> active = new ArrayList<>();
        List<String> pendingAdditions = new ArrayList<>();
        List<String> pendingRemovals = new ArrayList<>();
        String pendingMakerId = null;

        for (FirmEntitlementSummary row : rows) {
            if ("ACTIVE".equals(row.status()) && row.active()) {
                active.add(row.code());
            } else if ("PENDING_APPROVAL".equals(row.status()) && row.active()) {
                pendingAdditions.add(row.code());
                pendingMakerId = row.makerId();
            } else if ("PENDING_APPROVAL".equals(row.status()) && !row.active()) {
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
        List<FirmEntitlementSummary> currentRows = firmEntitlementRepository.findSummariesByFirmId(firmId);

        Map<String, FirmEntitlementSummary> currentByCode = new LinkedHashMap<>();
        for (FirmEntitlementSummary r : currentRows) {
            currentByCode.put(r.code(), r);
        }

        // Handle removals or cancellations of previous pending additions
        for (FirmEntitlementSummary existing : currentRows) {
            if (!requestedSet.contains(existing.code())) {
                if ("PENDING_APPROVAL".equals(existing.status()) && existing.active()) {
                    firmEntitlementRepository.deleteByFirmIdAndEntitlementId(firmId, existing.entitlementId());
                } else if (("ACTIVE".equals(existing.status()) && existing.active())
                        || ("PENDING_APPROVAL".equals(existing.status()) && !existing.active())) {
                    firmEntitlementRepository.updateState(
                            firmId,
                            existing.entitlementId(),
                            false,
                            "PENDING_APPROVAL",
                            caller.loginId(),
                            null
                    );
                }
            }
        }

        // Handle additions or restorations
        List<FirmEntitlementEntity> toInsert = new ArrayList<>();
        for (String code : requestedSet) {
            String entId = defIdByCode.get(code);
            FirmEntitlementSummary existing = currentByCode.get(code);
            if (existing == null) {
                toInsert.add(new FirmEntitlementEntity(
                        firmId,
                        entId,
                        true,
                        "PENDING_APPROVAL",
                        caller.loginId(),
                        null
                ));
            } else if ("PENDING_APPROVAL".equals(existing.status()) && !existing.active()) {
                firmEntitlementRepository.restoreActiveById(firmId, entId);
            } else if (!existing.active() && "ACTIVE".equals(existing.status())) {
                firmEntitlementRepository.updateState(
                        firmId,
                        entId,
                        true,
                        "PENDING_APPROVAL",
                        caller.loginId(),
                        null
                );
            }
        }
        if (!toInsert.isEmpty()) {
            firmEntitlementRepository.saveAllAndFlush(toInsert);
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

        String pendingMakerId = userEntitlementRepository.findSummariesByUserId(user.loginId()).stream()
                .filter(s -> "PENDING_APPROVAL".equals(s.status()) || "PENDING_REVOKE".equals(s.status()))
                .map(UserEntitlementSummary::makerId)
                .findFirst()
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
            userEntitlementRepository.deleteAllByUserId(user.loginId());
            List<UserEntitlementEntity> newEntities = requestedCodes.stream()
                    .map(code -> new UserEntitlementEntity(
                            user.loginId(),
                            targetFirmId,
                            defIdByCode.get(code),
                            "ACTIVE",
                            caller.loginId(),
                            caller.loginId()
                    ))
                    .toList();
            if (!newEntities.isEmpty()) {
                userEntitlementRepository.saveAllAndFlush(newEntities);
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

        String normalizedFirm = (firmIdFilter == null || firmIdFilter.isBlank()) ? null : firmIdFilter.trim();
        String normalizedUser = (userIdFilter == null || userIdFilter.isBlank()) ? null : userIdFilter.trim();

        return dataGroupAssignmentRepository.findActiveGroupAssignmentSummaries(normalizedFirm, normalizedUser)
                .stream()
                .map(a -> new AdminDtos.DataGroupAssignmentDto(
                        a.id(),
                        a.targetType(),
                        a.userId(),
                        a.externalFirm(),
                        a.dataGroupId(),
                        a.dataGroupName(),
                        parseSubsetJson(a.subsetItemIdsJson()),
                        a.assignedByRole(),
                        a.status(),
                        a.makerId(),
                        a.checkerId()
                ))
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

        DataGroupSummary group = dataGroupRepository.findSummaryById(request.dataGroupId().trim())
                .orElseThrow(() -> AdminProblemException.notFound(
                        "data-group-not-found",
                        "Data Group '" + request.dataGroupId() + "' was not found"
                ));

        if (!group.active() || !"ACTIVE".equals(group.status())) {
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
        userAccessStatusRepository.saveAndFlush(new UserAccessStatusEntity(
                targetUser.loginId(),
                targetUser.externalFirm(),
                true,
                caller.loginId(),
                now
        ));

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
            DataGroupSummary group,
            String targetType
    ) {
        String targetUserId = null;
        String targetFirmId;
        DataGroupScope groupScope = DataGroupScope.fromString(group.normalizedDataScope());

        String scopedFirmId = (!group.reusable()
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
            if (!regionEvaluationService.isScopeCompatibleWithPolicy(groupScope, firmPolicy)) {
                throw AdminProblemException.badRequest(
                        "data-group-scope-hidden-for-region",
                        "Data Group '" + group.id() + "' (scope: " + groupScope.name()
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
            if (!regionEvaluationService.isScopeCompatibleWithPolicy(groupScope, userPolicy)) {
                throw AdminProblemException.badRequest(
                        "data-group-scope-hidden-for-region",
                        "Data Group '" + group.id() + "' (scope: " + groupScope.name()
                                + ") cannot be assigned to " + userPolicy.userType() + " user '" + targetUserId
                                + "' in region '" + userPolicy.region()
                                + "' (visible types: " + userPolicy.visibleStaticDataTypes() + ")"
                );
            }
        } else {
            throw AdminProblemException.badRequest("invalid-target-type", "targetType must be FIRM or USER");
        }

        String assignmentId = "ASN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        dataGroupAssignmentRepository.saveAndFlush(new DataGroupAssignmentEntity(
                assignmentId,
                targetType,
                targetUserId,
                targetFirmId,
                group.id(),
                null,
                "MFE_ADMIN_GIDA",
                "PENDING_APPROVAL",
                caller.loginId(),
                null
        ));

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
            DataGroupSummary group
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

        boolean firmHoldsGroup = dataGroupAssignmentRepository.existsByTargetTypeAndExternalFirmAndDataGroupIdAndStatus(
                "FIRM",
                callerFirm,
                group.id(),
                "ACTIVE"
        );
        if (!firmHoldsGroup) {
            throw AdminProblemException.forbidden(
                    "data-group-not-assigned-to-firm",
                    "Data Group '" + group.id() + "' is not assigned to firm '" + callerFirm + "'"
            );
        }

        AdminDtos.DataGroupVisibilityPolicyDto firmPolicy =
                regionEvaluationService.evaluatePolicyForFirm(callerFirm);

        Map<String, String> itemTypeByStaticId = new LinkedHashMap<>();
        for (DataGroupItemRepository.GroupItemSummary item : dataGroupItemRepository.findSummariesByDataGroupId(group.id())) {
            itemTypeByStaticId.put(item.staticDataId(), item.staticDataType());
        }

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
            dataGroupAssignmentRepository.deleteByTargetTypeAndUserIdAndDataGroupId(
                    "USER",
                    targetUser.loginId(),
                    group.id()
            );
        }

        String assignmentId = "ASN-SUB-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        dataGroupAssignmentRepository.saveAndFlush(new DataGroupAssignmentEntity(
                assignmentId,
                "USER",
                targetUser.loginId(),
                callerFirm,
                group.id(),
                subsetJson,
                "MFE_ADMIN_EXT",
                status,
                caller.loginId(),
                checkerId
        ));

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
        List<UserEntitlementSummary> existingRows = userEntitlementRepository.findSummariesByUserId(userId);

        Map<String, UserEntitlementSummary> existingByCode = new LinkedHashMap<>();
        for (UserEntitlementSummary r : existingRows) {
            existingByCode.put(r.code(), r);
        }

        for (UserEntitlementSummary existing : existingRows) {
            if (!requestedSet.contains(existing.code())) {
                if ("PENDING_APPROVAL".equals(existing.status())) {
                    userEntitlementRepository.deleteByUserIdAndEntitlementId(userId, existing.entitlementId());
                } else if ("ACTIVE".equals(existing.status())) {
                    userEntitlementRepository.stagePendingRevoke(userId, existing.entitlementId(), makerId);
                }
            }
        }

        List<UserEntitlementEntity> toInsert = new ArrayList<>();
        for (String code : requestedSet) {
            UserEntitlementSummary existing = existingByCode.get(code);
            if (existing == null) {
                toInsert.add(new UserEntitlementEntity(
                        userId,
                        firmId,
                        defIdByCode.get(code),
                        "PENDING_APPROVAL",
                        makerId,
                        null
                ));
            } else if ("PENDING_REVOKE".equals(existing.status())) {
                userEntitlementRepository.updateStatusById(userId, existing.entitlementId(), "ACTIVE");
            }
        }
        if (!toInsert.isEmpty()) {
            userEntitlementRepository.saveAllAndFlush(toInsert);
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
        return firmEntitlementRepository.findEffectiveEntitlementCodes(firmId);
    }

    public AdminDtos.FirmSummaryDto loadFirmOrThrow(String firmId) {
        return firmSettingsRepository.findById(firmId)
                .map(regionEvaluationService::toFirmSummaryDto)
                .orElseThrow(() -> AdminProblemException.notFound("firm-not-found", "Firm '" + firmId + "' was not found"));
    }

    private Map<String, String> loadActiveEntitlementIdByCode() {
        Map<String, String> map = new LinkedHashMap<>();
        for (EntitlementDefinitionEntity ed : entitlementDefinitionRepository.findAllActiveWithActiveWorkflow()) {
            map.put(ed.getCode(), ed.getEntitlementId());
        }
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
}
