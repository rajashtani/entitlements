package com.ias.entitlement.api.admin;

import com.ias.entitlement.api.security.IasUserPrincipal;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Role- and firm-scoped Pending Approvals Queue enforcing {@code SOD-02} ({@code Maker_ID != Checker_ID}),
 * side-by-side {@code vN vs vN+1} Data Group diffs, atomic version promotion, and baseline audit logging.
 */
@Service
public class ApprovalQueueService {

    public static final String TYPE_DATA_GROUP = "DATA_GROUP";
    public static final String TYPE_ASSIGNMENT = "DATA_GROUP_ASSIGNMENT";
    public static final String TYPE_FIRM_CEILING = "FIRM_CEILING";
    public static final String TYPE_USER_ENTITLEMENT = "USER_ENTITLEMENT";

    private final JdbcClient jdbcClient;
    private final DataGroupAdminService dataGroupAdminService;
    private final FirmAndUserEntitlementService entitlementService;
    private final AuditLogService auditLogService;

    public ApprovalQueueService(
            JdbcClient jdbcClient,
            DataGroupAdminService dataGroupAdminService,
            FirmAndUserEntitlementService entitlementService,
            AuditLogService auditLogService
    ) {
        this.jdbcClient = jdbcClient;
        this.dataGroupAdminService = dataGroupAdminService;
        this.entitlementService = entitlementService;
        this.auditLogService = auditLogService;
    }

    public List<AdminDtos.PendingApprovalItemDto> listPendingApprovals(IasUserPrincipal caller) {
        String role = caller.role() == null ? "" : caller.role().toUpperCase(Locale.ROOT);
        List<AdminDtos.PendingApprovalItemDto> items = new ArrayList<>();

        if ("MFE_ADMIN_BIZ".equals(role) || "IT_SUPPORT_RO".equals(role)) {
            items.addAll(loadPendingDataGroups(caller));
        }
        if ("MFE_ADMIN_GIDA".equals(role) || "IT_SUPPORT_RO".equals(role)) {
            items.addAll(loadPendingFirmCeilings(caller));
            items.addAll(loadPendingAssignments(caller, false, null));
            items.addAll(loadPendingUserEntitlements(caller, false, null));
        }
        if ("MFE_ADMIN_EXT".equals(role)) {
            String firm = caller.externalFirm();
            if (firm != null && !firm.isBlank()) {
                items.addAll(loadPendingAssignments(caller, true, firm));
                items.addAll(loadPendingUserEntitlements(caller, true, firm));
            }
        }
        if ("IT_SUPPORT_RO".equals(role)) {
            items.addAll(loadPendingAssignments(caller, true, null));
            items.addAll(loadPendingUserEntitlements(caller, true, null));
        }

        return items;
    }

    @Transactional
    public AdminDtos.ApprovalActionResponse approve(IasUserPrincipal caller, String rawRecordId) {
        ResolvedTarget target = resolvePendingTarget(rawRecordId);
        verifyApprovalScope(caller, target);
        enforceSod02(caller, target);

        switch (target.entityType()) {
            case TYPE_DATA_GROUP -> promoteDataGroup(caller, target.key());
            case TYPE_ASSIGNMENT -> promoteAssignment(caller, target.key());
            case TYPE_FIRM_CEILING -> promoteFirmCeiling(caller, target.key());
            case TYPE_USER_ENTITLEMENT -> promoteUserEntitlements(caller, target.key());
            default -> throw AdminProblemException.badRequest("unknown-approval-type", "Unsupported approval type");
        }

        auditLogService.logAdminAction(
                caller,
                "APPROVE_" + target.entityType(),
                target.canonicalRecordId(),
                target.targetFirm(),
                Map.of(
                        "makerId", target.makerId(),
                        "checkerId", caller.loginId(),
                        "entityType", target.entityType(),
                        "status", "ACTIVE"
                )
        );

        return new AdminDtos.ApprovalActionResponse(
                target.canonicalRecordId(),
                target.entityType(),
                "APPROVE",
                "ACTIVE",
                caller.loginId()
        );
    }

    @Transactional
    public AdminDtos.ApprovalActionResponse reject(IasUserPrincipal caller, String rawRecordId) {
        ResolvedTarget target = resolvePendingTarget(rawRecordId);
        verifyApprovalScope(caller, target);

        switch (target.entityType()) {
            case TYPE_DATA_GROUP -> rejectDataGroup(target.key());
            case TYPE_ASSIGNMENT -> rejectAssignment(target.key());
            case TYPE_FIRM_CEILING -> rejectFirmCeiling(target.key());
            case TYPE_USER_ENTITLEMENT -> rejectUserEntitlements(target.key());
            default -> throw AdminProblemException.badRequest("unknown-approval-type", "Unsupported approval type");
        }

        auditLogService.logAdminAction(
                caller,
                "REJECT_" + target.entityType(),
                target.canonicalRecordId(),
                target.targetFirm(),
                Map.of(
                        "makerId", target.makerId(),
                        "rejectedBy", caller.loginId(),
                        "entityType", target.entityType(),
                        "status", "REJECTED"
                )
        );

        return new AdminDtos.ApprovalActionResponse(
                target.canonicalRecordId(),
                target.entityType(),
                "REJECT",
                "REJECTED",
                caller.loginId()
        );
    }

    // ==================== ATOMIC PROMOTION & REJECTION ====================

    private void promoteDataGroup(IasUserPrincipal caller, String draftId) {
        DataGroupAdminService.DbDataGroupRow draft = loadDataGroupRowOrThrow(draftId);
        if (draft.parentGroupId() != null) {
            // Versioned edit: atomically supersede parent vN, promote vN+1 to ACTIVE, and migrate assignments
            jdbcClient.sql("""
                    UPDATE mfe_data_groups
                    SET status = 'SUPERSEDED'
                    WHERE id = :parentId
                    """)
                    .param("parentId", draft.parentGroupId())
                    .update();

            jdbcClient.sql("""
                    UPDATE mfe_data_groups
                    SET status = 'ACTIVE',
                        checker_id = :checkerId
                    WHERE id = :draftId
                    """)
                    .param("checkerId", caller.loginId())
                    .param("draftId", draftId)
                    .update();

            jdbcClient.sql("""
                    UPDATE mfe_user_data_group_assignments
                    SET data_group_id = :draftId
                    WHERE data_group_id = :parentId
                    """)
                    .param("draftId", draftId)
                    .param("parentId", draft.parentGroupId())
                    .update();
        } else {
            jdbcClient.sql("""
                    UPDATE mfe_data_groups
                    SET status = 'ACTIVE',
                        checker_id = :checkerId
                    WHERE id = :draftId
                    """)
                    .param("checkerId", caller.loginId())
                    .param("draftId", draftId)
                    .update();
        }
    }

    private void rejectDataGroup(String draftId) {
        jdbcClient.sql("DELETE FROM mfe_data_group_items WHERE data_group_id = :id")
                .param("id", draftId)
                .update();
        jdbcClient.sql("DELETE FROM mfe_data_groups WHERE id = :id AND status = 'PENDING_APPROVAL'")
                .param("id", draftId)
                .update();
    }

    private void promoteAssignment(IasUserPrincipal caller, String assignmentId) {
        // Remove older duplicate active assignment for the same target + data_group_id if upgrading subset
        jdbcClient.sql("""
                DELETE FROM mfe_user_data_group_assignments
                WHERE id <> :id
                  AND status = 'ACTIVE'
                  AND EXISTS (
                      SELECT 1
                      FROM mfe_user_data_group_assignments src
                      WHERE src.id = :id
                        AND src.target_type = mfe_user_data_group_assignments.target_type
                        AND COALESCE(src.user_id, '__NONE__') = COALESCE(mfe_user_data_group_assignments.user_id, '__NONE__')
                        AND COALESCE(src.external_firm, '__NONE__') = COALESCE(mfe_user_data_group_assignments.external_firm, '__NONE__')
                        AND src.data_group_id = mfe_user_data_group_assignments.data_group_id
                  )
                """)
                .param("id", assignmentId)
                .update();

        jdbcClient.sql("""
                UPDATE mfe_user_data_group_assignments
                SET status = 'ACTIVE',
                    checker_id = :checkerId
                WHERE id = :id
                """)
                .param("checkerId", caller.loginId())
                .param("id", assignmentId)
                .update();
    }

    private void rejectAssignment(String assignmentId) {
        jdbcClient.sql("DELETE FROM mfe_user_data_group_assignments WHERE id = :id AND status = 'PENDING_APPROVAL'")
                .param("id", assignmentId)
                .update();
    }

    private void promoteFirmCeiling(IasUserPrincipal caller, String firmId) {
        // Delete approved removals (staged with is_active = false, status = PENDING_APPROVAL)
        jdbcClient.sql("""
                DELETE FROM firm_entitlements
                WHERE firm_id = :firmId
                  AND status = 'PENDING_APPROVAL'
                  AND is_active = false
                """)
                .param("firmId", firmId)
                .update();

        // Activate approved additions
        jdbcClient.sql("""
                UPDATE firm_entitlements
                SET status = 'ACTIVE',
                    checker_id = :checkerId
                WHERE firm_id = :firmId
                  AND status = 'PENDING_APPROVAL'
                  AND is_active = true
                """)
                .param("checkerId", caller.loginId())
                .param("firmId", firmId)
                .update();
    }

    private void rejectFirmCeiling(String firmId) {
        jdbcClient.sql("""
                DELETE FROM firm_entitlements
                WHERE firm_id = :firmId
                  AND status = 'PENDING_APPROVAL'
                  AND is_active = true
                """)
                .param("firmId", firmId)
                .update();

        jdbcClient.sql("""
                UPDATE firm_entitlements
                SET is_active = true,
                    status = 'ACTIVE'
                WHERE firm_id = :firmId
                  AND status = 'PENDING_APPROVAL'
                  AND is_active = false
                """)
                .param("firmId", firmId)
                .update();
    }

    private void promoteUserEntitlements(IasUserPrincipal caller, String userId) {
        jdbcClient.sql("DELETE FROM user_entitlements WHERE user_id = :userId AND status = 'PENDING_REVOKE'")
                .param("userId", userId)
                .update();

        jdbcClient.sql("""
                UPDATE user_entitlements
                SET status = 'ACTIVE',
                    checker_id = :checkerId
                WHERE user_id = :userId
                  AND status = 'PENDING_APPROVAL'
                """)
                .param("checkerId", caller.loginId())
                .param("userId", userId)
                .update();
    }

    private void rejectUserEntitlements(String userId) {
        jdbcClient.sql("DELETE FROM user_entitlements WHERE user_id = :userId AND status = 'PENDING_APPROVAL'")
                .param("userId", userId)
                .update();

        jdbcClient.sql("""
                UPDATE user_entitlements
                SET status = 'ACTIVE'
                WHERE user_id = :userId
                  AND status = 'PENDING_REVOKE'
                """)
                .param("userId", userId)
                .update();
    }

    // ==================== QUEUE LOADERS & DIFF BUILDERS ====================

    private List<AdminDtos.PendingApprovalItemDto> loadPendingDataGroups(IasUserPrincipal caller) {
        List<DataGroupAdminService.DbDataGroupRow> drafts = jdbcClient.sql("""
                SELECT id, group_code, version, parent_group_id, name, region, group_type,
                       is_reusable, target_firm_id, allows_direct_issuance, placing_dealer_restricted,
                       status, is_active, maker_id, checker_id
                FROM mfe_data_groups
                WHERE status = 'PENDING_APPROVAL'
                  AND is_active = true
                ORDER BY region, group_code, version
                """)
                .query(dataGroupAdminService::mapGroupRow)
                .list();

        List<AdminDtos.PendingApprovalItemDto> result = new ArrayList<>();
        for (DataGroupAdminService.DbDataGroupRow draft : drafts) {
            AdminDtos.DataGroupDiffDto diff = buildDataGroupDiff(draft);
            boolean isEdit = draft.parentGroupId() != null;
            String title = isEdit
                    ? "Data Group Edit: " + draft.name() + " (v" + (draft.version() - 1) + " -> v" + draft.version() + ")"
                    : "New Data Group: " + draft.name() + " (v1)";
            String summary = isEdit
                    ? "+" + diff.addedItems().size() + " added, -" + diff.removedItems().size()
                            + " removed, " + diff.unchangedItems().size() + " unchanged"
                    : diff.proposedVersion().items().size() + " static data items (" + draft.region() + ")";

            result.add(new AdminDtos.PendingApprovalItemDto(
                    draft.id(),
                    TYPE_DATA_GROUP,
                    title,
                    summary,
                    draft.region(),
                    draft.targetFirmId(),
                    null,
                    "PENDING_APPROVAL",
                    draft.makerId(),
                    caller.loginId().equalsIgnoreCase(draft.makerId()),
                    diff,
                    null,
                    null
            ));
        }
        return result;
    }

    private AdminDtos.DataGroupDiffDto buildDataGroupDiff(DataGroupAdminService.DbDataGroupRow draft) {
        List<AdminDtos.DataGroupItemDto> proposedItems = dataGroupAdminService.loadResolvedItems(draft.id());
        AdminDtos.DataGroupSnapshotDto proposedSnap = new AdminDtos.DataGroupSnapshotDto(
                draft.id(),
                draft.version(),
                draft.name(),
                draft.region(),
                draft.groupType(),
                DataGroupAdminService.resolveStaticDataType(proposedItems, draft.region(), draft.groupType()),
                draft.isReusable(),
                draft.targetFirmId(),
                draft.allowsDirectIssuance(),
                draft.placingDealerRestricted(),
                proposedItems
        );

        if (draft.parentGroupId() == null) {
            return new AdminDtos.DataGroupDiffDto(null, proposedSnap, proposedItems, List.of(), List.of());
        }

        DataGroupAdminService.DbDataGroupRow active = loadDataGroupRowOrThrow(draft.parentGroupId());
        List<AdminDtos.DataGroupItemDto> activeItems = dataGroupAdminService.loadResolvedItems(active.id());
        AdminDtos.DataGroupSnapshotDto activeSnap = new AdminDtos.DataGroupSnapshotDto(
                active.id(),
                active.version(),
                active.name(),
                active.region(),
                active.groupType(),
                DataGroupAdminService.resolveStaticDataType(activeItems, active.region(), active.groupType()),
                active.isReusable(),
                active.targetFirmId(),
                active.allowsDirectIssuance(),
                active.placingDealerRestricted(),
                activeItems
        );

        Map<String, AdminDtos.DataGroupItemDto> activeByKey = new LinkedHashMap<>();
        for (AdminDtos.DataGroupItemDto item : activeItems) {
            activeByKey.put(item.staticDataType() + ":" + item.staticDataId(), item);
        }
        Map<String, AdminDtos.DataGroupItemDto> proposedByKey = new LinkedHashMap<>();
        for (AdminDtos.DataGroupItemDto item : proposedItems) {
            proposedByKey.put(item.staticDataType() + ":" + item.staticDataId(), item);
        }

        List<AdminDtos.DataGroupItemDto> added = new ArrayList<>();
        List<AdminDtos.DataGroupItemDto> unchanged = new ArrayList<>();
        for (Map.Entry<String, AdminDtos.DataGroupItemDto> entry : proposedByKey.entrySet()) {
            if (activeByKey.containsKey(entry.getKey())) {
                unchanged.add(entry.getValue());
            } else {
                added.add(entry.getValue());
            }
        }
        List<AdminDtos.DataGroupItemDto> removed = new ArrayList<>();
        for (Map.Entry<String, AdminDtos.DataGroupItemDto> entry : activeByKey.entrySet()) {
            if (!proposedByKey.containsKey(entry.getKey())) {
                removed.add(entry.getValue());
            }
        }

        return new AdminDtos.DataGroupDiffDto(activeSnap, proposedSnap, added, removed, unchanged);
    }

    private List<AdminDtos.PendingApprovalItemDto> loadPendingFirmCeilings(IasUserPrincipal caller) {
        List<String> pendingFirms = jdbcClient.sql("""
                SELECT DISTINCT firm_id
                FROM firm_entitlements
                WHERE status = 'PENDING_APPROVAL'
                ORDER BY firm_id
                """)
                .query(String.class)
                .list();

        List<AdminDtos.PendingApprovalItemDto> result = new ArrayList<>();
        for (String firmId : pendingFirms) {
            AdminDtos.FirmEntitlementsResponse detail = entitlementService.getFirmEntitlements(caller, firmId);
            String makerId = detail.pendingMakerId() != null ? detail.pendingMakerId() : "unknown";
            result.add(new AdminDtos.PendingApprovalItemDto(
                    "FIRM_ENT:" + firmId,
                    TYPE_FIRM_CEILING,
                    "Firm Entitlement Ceiling: " + detail.firmName(),
                    "+" + detail.pendingAdditions().size() + " added, -" + detail.pendingRemovals().size() + " removed",
                    detail.region(),
                    firmId,
                    null,
                    "PENDING_APPROVAL",
                    makerId,
                    caller.loginId().equalsIgnoreCase(makerId),
                    null,
                    new AdminDtos.EntitlementSetDiffDto(
                            detail.activeEntitlements(),
                            detail.pendingAdditions(),
                            detail.pendingRemovals()
                    ),
                    null
            ));
        }
        return result;
    }

    private List<AdminDtos.PendingApprovalItemDto> loadPendingAssignments(
            IasUserPrincipal caller,
            boolean extSubsetOnly,
            String firmFilter
    ) {
        List<AdminDtos.DataGroupAssignmentDto> pending = jdbcClient.sql("""
                SELECT a.id, a.target_type, a.user_id, a.external_firm, a.data_group_id,
                       g.name AS data_group_name, g.region, a.subset_item_ids_json,
                       a.status, a.maker_id, a.checker_id
                FROM mfe_user_data_group_assignments a
                JOIN mfe_data_groups g ON g.id = a.data_group_id
                WHERE a.status = 'PENDING_APPROVAL'
                ORDER BY a.id
                """)
                .query((rs, rowNum) -> new AdminDtos.DataGroupAssignmentDto(
                        rs.getString("id"),
                        rs.getString("target_type"),
                        rs.getString("user_id"),
                        rs.getString("external_firm"),
                        rs.getString("data_group_id"),
                        rs.getString("data_group_name"),
                        rs.getString("region"),
                        entitlementService.parseSubsetJson(rs.getString("subset_item_ids_json")),
                        rs.getString("status"),
                        rs.getString("maker_id"),
                        rs.getString("checker_id")
                ))
                .list();

        List<AdminDtos.PendingApprovalItemDto> result = new ArrayList<>();
        for (AdminDtos.DataGroupAssignmentDto asn : pending) {
            boolean isSubset = !asn.subsetItemIds().isEmpty();
            if (extSubsetOnly != isSubset) {
                continue;
            }
            if (firmFilter != null && !firmFilter.equalsIgnoreCase(asn.externalFirm())) {
                continue;
            }
            String targetLabel = "FIRM".equalsIgnoreCase(asn.targetType())
                    ? "Firm " + asn.externalFirm()
                    : "User " + asn.userId();
            String title = isSubset
                    ? "Data Group Subset: " + asn.dataGroupName() + " -> " + targetLabel
                    : "Data Group Assignment: " + asn.dataGroupName() + " -> " + targetLabel;
            String summary = isSubset
                    ? asn.subsetItemIds().size() + " subset items selected"
                    : "Full Data Group (" + asn.region() + ")";

            result.add(new AdminDtos.PendingApprovalItemDto(
                    asn.id(),
                    TYPE_ASSIGNMENT,
                    title,
                    summary,
                    asn.region(),
                    asn.externalFirm(),
                    asn.userId(),
                    "PENDING_APPROVAL",
                    asn.makerId(),
                    caller.loginId().equalsIgnoreCase(asn.makerId()),
                    null,
                    null,
                    asn
            ));
        }
        return result;
    }

    private List<AdminDtos.PendingApprovalItemDto> loadPendingUserEntitlements(
            IasUserPrincipal caller,
            boolean externalFirmOnly,
            String firmFilter
    ) {
        List<PendingUserHeader> users = jdbcClient.sql("""
                SELECT DISTINCT user_id, firm_id
                FROM user_entitlements
                WHERE status IN ('PENDING_APPROVAL', 'PENDING_REVOKE')
                ORDER BY user_id
                """)
                .query((rs, rowNum) -> new PendingUserHeader(
                        rs.getString("user_id"),
                        rs.getString("firm_id")
                ))
                .list();

        List<AdminDtos.PendingApprovalItemDto> result = new ArrayList<>();
        for (PendingUserHeader hdr : users) {
            boolean isExternal = hdr.firmId() != null && !hdr.firmId().isBlank();
            if (externalFirmOnly != isExternal) {
                continue;
            }
            if (firmFilter != null && !firmFilter.equalsIgnoreCase(hdr.firmId())) {
                continue;
            }

            List<String> activeCodes = jdbcClient.sql("""
                    SELECT ed.code
                    FROM user_entitlements ue
                    JOIN entitlement_definitions ed ON ed.entitlement_id = ue.entitlement_id
                    WHERE ue.user_id = :userId AND ue.status IN ('ACTIVE', 'PENDING_REVOKE')
                    ORDER BY ed.code
                    """)
                    .param("userId", hdr.userId())
                    .query(String.class)
                    .list();

            List<String> addCodes = jdbcClient.sql("""
                    SELECT ed.code
                    FROM user_entitlements ue
                    JOIN entitlement_definitions ed ON ed.entitlement_id = ue.entitlement_id
                    WHERE ue.user_id = :userId AND ue.status = 'PENDING_APPROVAL'
                    ORDER BY ed.code
                    """)
                    .param("userId", hdr.userId())
                    .query(String.class)
                    .list();

            List<String> removeCodes = jdbcClient.sql("""
                    SELECT ed.code
                    FROM user_entitlements ue
                    JOIN entitlement_definitions ed ON ed.entitlement_id = ue.entitlement_id
                    WHERE ue.user_id = :userId AND ue.status = 'PENDING_REVOKE'
                    ORDER BY ed.code
                    """)
                    .param("userId", hdr.userId())
                    .query(String.class)
                    .list();

            String makerId = jdbcClient.sql("""
                    SELECT maker_id
                    FROM user_entitlements
                    WHERE user_id = :userId AND status IN ('PENDING_APPROVAL', 'PENDING_REVOKE')
                    FETCH FIRST 1 ROWS ONLY
                    """)
                    .param("userId", hdr.userId())
                    .query(String.class)
                    .optional()
                    .orElse("unknown");

            result.add(new AdminDtos.PendingApprovalItemDto(
                    "USER_ENT:" + hdr.userId(),
                    TYPE_USER_ENTITLEMENT,
                    (isExternal ? "External" : "Internal") + " User Entitlements: " + hdr.userId(),
                    "+" + addCodes.size() + " added, -" + removeCodes.size() + " removed",
                    null,
                    hdr.firmId(),
                    hdr.userId(),
                    "PENDING_APPROVAL",
                    makerId,
                    caller.loginId().equalsIgnoreCase(makerId),
                    null,
                    new AdminDtos.EntitlementSetDiffDto(activeCodes, addCodes, removeCodes),
                    null
            ));
        }
        return result;
    }

    // ==================== RESOLUTION & SOD-02 ENFORCEMENT ====================

    private ResolvedTarget resolvePendingTarget(String rawRecordId) {
        if (rawRecordId == null || rawRecordId.isBlank()) {
            throw AdminProblemException.badRequest("missing-record-id", "Approval recordId is required");
        }
        String trimmed = rawRecordId.trim();

        if (trimmed.startsWith("FIRM_ENT:")) {
            String firmId = trimmed.substring("FIRM_ENT:".length());
            String makerId = jdbcClient.sql("""
                    SELECT maker_id FROM firm_entitlements
                    WHERE firm_id = :firmId AND status = 'PENDING_APPROVAL'
                    FETCH FIRST 1 ROWS ONLY
                    """)
                    .param("firmId", firmId)
                    .query(String.class)
                    .optional()
                    .orElseThrow(() -> AdminProblemException.notFound(
                            "pending-approval-not-found",
                            "No pending firm ceiling approval found for '" + firmId + "'"
                    ));
            return new ResolvedTarget("FIRM_ENT:" + firmId, TYPE_FIRM_CEILING, firmId, makerId, firmId, false);
        }

        if (trimmed.startsWith("USER_ENT:")) {
            String userId = trimmed.substring("USER_ENT:".length());
            return resolveUserEntitlementTarget(userId);
        }

        String bareId = trimmed.startsWith("DG:")
                ? trimmed.substring("DG:".length())
                : (trimmed.startsWith("ASN:") ? trimmed.substring("ASN:".length()) : trimmed);

        Optional<DataGroupAdminService.DbDataGroupRow> dgOpt = jdbcClient.sql("""
                SELECT id, group_code, version, parent_group_id, name, region, group_type,
                       is_reusable, target_firm_id, allows_direct_issuance, placing_dealer_restricted,
                       status, is_active, maker_id, checker_id
                FROM mfe_data_groups
                WHERE id = :id AND status = 'PENDING_APPROVAL' AND is_active = true
                """)
                .param("id", bareId)
                .query(dataGroupAdminService::mapGroupRow)
                .optional();

        if (dgOpt.isPresent()) {
            DataGroupAdminService.DbDataGroupRow dg = dgOpt.get();
            return new ResolvedTarget(dg.id(), TYPE_DATA_GROUP, dg.id(), dg.makerId(), dg.targetFirmId(), false);
        }

        Optional<AssignmentMeta> asnOpt = jdbcClient.sql("""
                SELECT id, external_firm, subset_item_ids_json, maker_id
                FROM mfe_user_data_group_assignments
                WHERE id = :id AND status = 'PENDING_APPROVAL'
                """)
                .param("id", bareId)
                .query((rs, rowNum) -> new AssignmentMeta(
                        rs.getString("id"),
                        rs.getString("external_firm"),
                        rs.getString("subset_item_ids_json") != null && !rs.getString("subset_item_ids_json").isBlank(),
                        rs.getString("maker_id")
                ))
                .optional();

        if (asnOpt.isPresent()) {
            AssignmentMeta asn = asnOpt.get();
            return new ResolvedTarget(
                    asn.id(),
                    TYPE_ASSIGNMENT,
                    asn.id(),
                    asn.makerId(),
                    asn.externalFirm(),
                    asn.isExtSubset()
            );
        }

        // Also allow bare userId if pending user_entitlements exist
        Optional<String> userEntMaker = jdbcClient.sql("""
                SELECT maker_id FROM user_entitlements
                WHERE user_id = :userId AND status IN ('PENDING_APPROVAL', 'PENDING_REVOKE')
                FETCH FIRST 1 ROWS ONLY
                """)
                .param("userId", bareId)
                .query(String.class)
                .optional();
        if (userEntMaker.isPresent()) {
            return resolveUserEntitlementTarget(bareId);
        }

        throw AdminProblemException.notFound(
                "pending-approval-not-found",
                "Pending approval record '" + rawRecordId + "' was not found"
        );
    }

    private ResolvedTarget resolveUserEntitlementTarget(String userId) {
        return jdbcClient.sql("""
                SELECT maker_id, firm_id
                FROM user_entitlements
                WHERE user_id = :userId AND status IN ('PENDING_APPROVAL', 'PENDING_REVOKE')
                FETCH FIRST 1 ROWS ONLY
                """)
                .param("userId", userId)
                .query((rs, rowNum) -> {
                    String firmId = rs.getString("firm_id");
                    boolean isExternal = firmId != null && !firmId.isBlank();
                    return new ResolvedTarget(
                            "USER_ENT:" + userId,
                            TYPE_USER_ENTITLEMENT,
                            userId,
                            rs.getString("maker_id"),
                            firmId,
                            isExternal
                    );
                })
                .optional()
                .orElseThrow(() -> AdminProblemException.notFound(
                        "pending-approval-not-found",
                        "No pending user entitlement approval found for '" + userId + "'"
                ));
    }

    private void verifyApprovalScope(IasUserPrincipal caller, ResolvedTarget target) {
        String role = caller.role() == null ? "" : caller.role().toUpperCase(Locale.ROOT);
        switch (target.entityType()) {
            case TYPE_DATA_GROUP -> {
                if (!"MFE_ADMIN_BIZ".equals(role)) {
                    throw AdminProblemException.forbidden(
                            "biz-checker-required",
                            "Only MFE_ADMIN_BIZ can approve or reject Data Groups"
                    );
                }
            }
            case TYPE_FIRM_CEILING -> {
                if (!"MFE_ADMIN_GIDA".equals(role)) {
                    throw AdminProblemException.forbidden(
                            "gida-checker-required",
                            "Only MFE_ADMIN_GIDA can approve or reject firm entitlement ceilings"
                    );
                }
            }
            case TYPE_ASSIGNMENT, TYPE_USER_ENTITLEMENT -> {
                if (target.isExternalFirmScoped()) {
                    if (!"MFE_ADMIN_EXT".equals(role)
                            || caller.externalFirm() == null
                            || !caller.externalFirm().equalsIgnoreCase(target.targetFirm())) {
                        throw AdminProblemException.forbidden(
                                "ext-firm-checker-required",
                                "Only an MFE_ADMIN_EXT within firm '" + target.targetFirm() + "' can approve or reject this request"
                        );
                    }
                } else {
                    if (!"MFE_ADMIN_GIDA".equals(role)) {
                        throw AdminProblemException.forbidden(
                                "gida-checker-required",
                                "Only MFE_ADMIN_GIDA can approve or reject GIDA assignments and internal user entitlements"
                        );
                    }
                }
            }
            default -> throw AdminProblemException.forbidden("role-not-authorized", "Not authorized");
        }
    }

    private void enforceSod02(IasUserPrincipal caller, ResolvedTarget target) {
        if (target.makerId() != null && target.makerId().equalsIgnoreCase(caller.loginId())) {
            auditLogService.logAdminAction(
                    caller,
                    "DENIED_SELF_APPROVAL_SOD02",
                    target.canonicalRecordId(),
                    target.targetFirm(),
                    Map.of("rule", "SOD-02", "makerId", target.makerId(), "actorId", caller.loginId())
            );
            throw AdminProblemException.forbidden(
                    "sod-02-self-approval-denied",
                    "SOD-02 violation: actor '" + caller.loginId()
                            + "' cannot approve own change '" + target.canonicalRecordId()
                            + "' (Maker_ID == Checker_ID)",
                    Map.of(
                            "rule", "SOD-02",
                            "makerId", target.makerId(),
                            "actorId", caller.loginId(),
                            "recordId", target.canonicalRecordId()
                    )
            );
        }
    }

    private DataGroupAdminService.DbDataGroupRow loadDataGroupRowOrThrow(String id) {
        return jdbcClient.sql("""
                SELECT id, group_code, version, parent_group_id, name, region, group_type,
                       is_reusable, target_firm_id, allows_direct_issuance, placing_dealer_restricted,
                       status, is_active, maker_id, checker_id
                FROM mfe_data_groups
                WHERE id = :id
                """)
                .param("id", id)
                .query(dataGroupAdminService::mapGroupRow)
                .optional()
                .orElseThrow(() -> AdminProblemException.notFound("data-group-not-found", "Data Group '" + id + "' not found"));
    }

    private record PendingUserHeader(String userId, String firmId) {
    }

    private record AssignmentMeta(String id, String externalFirm, boolean isExtSubset, String makerId) {
    }

    private record ResolvedTarget(
            String canonicalRecordId,
            String entityType,
            String key,
            String makerId,
            String targetFirm,
            boolean isExternalFirmScoped
    ) {
    }
}
