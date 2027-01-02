package com.ias.entitlement.api.admin;

import com.ias.entitlement.api.repository.DataGroupAssignmentRepository;
import com.ias.entitlement.api.repository.DataGroupAssignmentRepository.AssignmentSummary;
import com.ias.entitlement.api.repository.DataGroupItemRepository;
import com.ias.entitlement.api.repository.DataGroupRepository;
import com.ias.entitlement.api.repository.DataGroupRepository.DataGroupSummary;
import com.ias.entitlement.api.repository.FirmEntitlementRepository;
import com.ias.entitlement.api.repository.FirmEntitlementRepository.FirmEntitlementSummary;
import com.ias.entitlement.api.repository.UserEntitlementRepository;
import com.ias.entitlement.api.repository.UserEntitlementRepository.UserEntitlementSummary;
import com.ias.entitlement.api.security.IasUserPrincipal;
import lombok.RequiredArgsConstructor;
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
@RequiredArgsConstructor
public class ApprovalQueueService {

    public static final String TYPE_DATA_GROUP = "DATA_GROUP";
    public static final String TYPE_ASSIGNMENT = "DATA_GROUP_ASSIGNMENT";
    public static final String TYPE_FIRM_CEILING = "FIRM_CEILING";
    public static final String TYPE_USER_ENTITLEMENT = "USER_ENTITLEMENT";
    public static final String TYPE_USER_BUNDLE = "USER_ACCESS_BUNDLE";

    private final DataGroupRepository dataGroupRepository;
    private final DataGroupItemRepository dataGroupItemRepository;
    private final DataGroupAssignmentRepository dataGroupAssignmentRepository;
    private final FirmEntitlementRepository firmEntitlementRepository;
    private final UserEntitlementRepository userEntitlementRepository;
    private final DataGroupAdminService dataGroupAdminService;
    private final FirmAndUserEntitlementService entitlementService;
    private final AuditLogService auditLogService;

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
                items.addAll(loadPendingExternalUserBundles(caller, firm));
            }
        }
        if ("IT_SUPPORT_RO".equals(role)) {
            items.addAll(loadPendingExternalUserBundles(caller, null));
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
            case TYPE_USER_BUNDLE -> promoteExternalUserBundle(caller, target.key());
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
            case TYPE_USER_BUNDLE -> rejectExternalUserBundle(target.key());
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
        DataGroupSummary draft = loadDataGroupSummaryOrThrow(draftId);
        if (draft.parentGroupId() != null) {
            dataGroupRepository.updateStatusById(draft.parentGroupId(), "SUPERSEDED");
            dataGroupRepository.promoteDraft(draftId, caller.loginId());
            dataGroupAssignmentRepository.migrateAssignmentsToNewVersion(draft.parentGroupId(), draftId);
        } else {
            dataGroupRepository.promoteDraft(draftId, caller.loginId());
        }
    }

    private void rejectDataGroup(String draftId) {
        dataGroupItemRepository.deleteByDataGroupId(draftId);
        dataGroupRepository.deletePendingById(draftId);
    }

    private void promoteAssignment(IasUserPrincipal caller, String assignmentId) {
        dataGroupAssignmentRepository.deleteDuplicateActiveAssignmentsForPending(assignmentId);
        dataGroupAssignmentRepository.promoteAssignment(assignmentId, caller.loginId());
    }

    private void rejectAssignment(String assignmentId) {
        dataGroupAssignmentRepository.deletePendingById(assignmentId);
    }

    private void promoteFirmCeiling(IasUserPrincipal caller, String firmId) {
        firmEntitlementRepository.deletePendingByFirmIdAndActive(firmId, false);
        firmEntitlementRepository.promotePendingAdditions(firmId, caller.loginId());
    }

    private void rejectFirmCeiling(String firmId) {
        firmEntitlementRepository.deletePendingByFirmIdAndActive(firmId, true);
        firmEntitlementRepository.restorePendingRemovals(firmId);
    }

    private void promoteUserEntitlements(IasUserPrincipal caller, String userId) {
        userEntitlementRepository.deleteByUserIdAndStatus(userId, "PENDING_REVOKE");
        userEntitlementRepository.promotePendingAdditions(userId, caller.loginId());
    }

    private void rejectUserEntitlements(String userId) {
        userEntitlementRepository.deleteByUserIdAndStatus(userId, "PENDING_APPROVAL");
        userEntitlementRepository.restorePendingRevocations(userId);
    }

    private void promoteExternalUserBundle(IasUserPrincipal caller, String userId) {
        promoteUserEntitlements(caller, userId);
        List<AssignmentSummary> pendingAssignments =
                dataGroupAssignmentRepository.findPendingExtUserAssignments(userId);
        for (AssignmentSummary asn : pendingAssignments) {
            dataGroupAssignmentRepository.deleteDuplicateActiveAssignmentsForPending(asn.id());
            dataGroupAssignmentRepository.promoteAssignment(asn.id(), caller.loginId());
        }
    }

    private void rejectExternalUserBundle(String userId) {
        rejectUserEntitlements(userId);
        dataGroupAssignmentRepository.deletePendingExtUserAssignments(userId);
    }

    // ==================== QUEUE LOADERS & DIFF BUILDERS ====================

    private List<AdminDtos.PendingApprovalItemDto> loadPendingDataGroups(IasUserPrincipal caller) {
        List<DataGroupSummary> drafts = dataGroupRepository.findByActiveTrueAndStatusInOrderByGroupCodeAscVersionAsc(
                List.of("PENDING_APPROVAL")
        );
        if (drafts.isEmpty()) {
            return List.of();
        }

        Set<String> groupIdsToLoad = new LinkedHashSet<>();
        for (DataGroupSummary draft : drafts) {
            groupIdsToLoad.add(draft.id());
            if (draft.parentGroupId() != null) {
                groupIdsToLoad.add(draft.parentGroupId());
            }
        }
        Map<String, List<AdminDtos.DataGroupItemDto>> itemsByGroupId =
                dataGroupAdminService.loadResolvedItemsBatch(groupIdsToLoad);

        List<AdminDtos.PendingApprovalItemDto> result = new ArrayList<>(drafts.size());
        for (DataGroupSummary draft : drafts) {
            AdminDtos.DataGroupDiffDto diff = buildDataGroupDiff(draft, itemsByGroupId);
            boolean isEdit = draft.parentGroupId() != null;
            String title = isEdit
                    ? "Data Group Edit: " + draft.name() + " (v" + (draft.version() - 1) + " -> v" + draft.version() + ")"
                    : "New Data Group: " + draft.name() + " (v1)";
            String scopeLabel = draft.reusable()
                    ? "Generic Template"
                    : "Firm: " + draft.targetFirmId();
            String summary = isEdit
                    ? "+" + diff.addedItems().size() + " added, -" + diff.removedItems().size()
                            + " removed, " + diff.unchangedItems().size() + " unchanged"
                    : diff.proposedVersion().items().size() + " static data items (" + scopeLabel + ")";

            result.add(new AdminDtos.PendingApprovalItemDto(
                    draft.id(),
                    TYPE_DATA_GROUP,
                    title,
                    summary,
                    null,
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

    private AdminDtos.DataGroupDiffDto buildDataGroupDiff(
            DataGroupSummary draft,
            Map<String, List<AdminDtos.DataGroupItemDto>> itemsByGroupId
    ) {
        List<AdminDtos.DataGroupItemDto> proposedItems = itemsByGroupId.getOrDefault(draft.id(), List.of());
        AdminDtos.DataGroupSnapshotDto proposedSnap = new AdminDtos.DataGroupSnapshotDto(
                draft.id(),
                draft.version(),
                draft.name(),
                draft.normalizedDataScope(),
                draft.isScopeLocked(),
                DataGroupAdminService.resolveStaticDataTypes(proposedItems),
                draft.reusable(),
                draft.targetFirmId(),
                proposedItems
        );

        if (draft.parentGroupId() == null) {
            return new AdminDtos.DataGroupDiffDto(null, proposedSnap, proposedItems, List.of(), List.of());
        }

        DataGroupSummary active = loadDataGroupSummaryOrThrow(draft.parentGroupId());
        List<AdminDtos.DataGroupItemDto> activeItems = itemsByGroupId.getOrDefault(active.id(), List.of());
        AdminDtos.DataGroupSnapshotDto activeSnap = new AdminDtos.DataGroupSnapshotDto(
                active.id(),
                active.version(),
                active.name(),
                active.normalizedDataScope(),
                active.isScopeLocked(),
                DataGroupAdminService.resolveStaticDataTypes(activeItems),
                active.reusable(),
                active.targetFirmId(),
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
        List<String> pendingFirms = firmEntitlementRepository.findDistinctFirmIdsByPendingApproval();

        List<AdminDtos.PendingApprovalItemDto> result = new ArrayList<>(pendingFirms.size());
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
        List<AssignmentSummary> pending = dataGroupAssignmentRepository.findPendingAssignmentSummaries();

        List<AdminDtos.PendingApprovalItemDto> result = new ArrayList<>();
        for (AssignmentSummary row : pending) {
            boolean isExtClientAssignment = "MFE_ADMIN_EXT".equalsIgnoreCase(row.assignedByRole());
            if (extSubsetOnly != isExtClientAssignment) {
                continue;
            }
            if (firmFilter != null && !firmFilter.equalsIgnoreCase(row.externalFirm())) {
                continue;
            }
            AdminDtos.DataGroupAssignmentDto asn = new AdminDtos.DataGroupAssignmentDto(
                    row.id(),
                    row.targetType(),
                    row.userId(),
                    row.externalFirm(),
                    row.dataGroupId(),
                    row.dataGroupName(),
                    row.subsetItemIds() != null ? row.subsetItemIds() : List.of(),
                    row.assignedByRole(),
                    row.status(),
                    row.makerId(),
                    row.checkerId()
            );

            String targetLabel = "FIRM".equalsIgnoreCase(asn.targetType())
                    ? "Firm " + asn.externalFirm()
                    : "User " + asn.userId();
            String title = isExtClientAssignment
                    ? "Data Group Access: " + asn.dataGroupName() + " -> " + targetLabel
                    : "Data Group Assignment: " + asn.dataGroupName() + " -> " + targetLabel;
            String summary = isExtClientAssignment
                    ? asn.subsetItemIds().size() + " items selected"
                    : "Full Data Group";

            result.add(new AdminDtos.PendingApprovalItemDto(
                    asn.id(),
                    TYPE_ASSIGNMENT,
                    title,
                    summary,
                    null,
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
        List<String> pendingUserIds = userEntitlementRepository.findDistinctPendingUserIds();
        if (pendingUserIds.isEmpty()) {
            return List.of();
        }

        Map<String, List<UserEntitlementSummary>> rowsByUser = new LinkedHashMap<>();
        for (UserEntitlementSummary row : userEntitlementRepository.findSummariesByUserIdIn(pendingUserIds)) {
            rowsByUser.computeIfAbsent(row.userId(), ignored -> new ArrayList<>()).add(row);
        }

        List<AdminDtos.PendingApprovalItemDto> result = new ArrayList<>();
        for (String userId : pendingUserIds) {
            List<UserEntitlementSummary> userRows = rowsByUser.getOrDefault(userId, List.of());
            UserEntitlementSummary firstPending = userRows.stream()
                    .filter(r -> "PENDING_APPROVAL".equals(r.status()) || "PENDING_REVOKE".equals(r.status()))
                    .findFirst()
                    .orElse(null);
            if (firstPending == null) {
                continue;
            }

            String firmId = firstPending.firmId();
            boolean isExternal = firmId != null && !firmId.isBlank();
            if (externalFirmOnly != isExternal) {
                continue;
            }
            if (firmFilter != null && !firmFilter.equalsIgnoreCase(firmId)) {
                continue;
            }

            List<String> activeCodes = new ArrayList<>();
            List<String> addCodes = new ArrayList<>();
            List<String> removeCodes = new ArrayList<>();

            for (UserEntitlementSummary r : userRows) {
                if ("ACTIVE".equals(r.status())) {
                    activeCodes.add(r.code());
                } else if ("PENDING_REVOKE".equals(r.status())) {
                    activeCodes.add(r.code());
                    removeCodes.add(r.code());
                } else if ("PENDING_APPROVAL".equals(r.status())) {
                    addCodes.add(r.code());
                }
            }

            String makerId = firstPending.makerId() != null ? firstPending.makerId() : "unknown";
            result.add(new AdminDtos.PendingApprovalItemDto(
                    "USER_ENT:" + userId,
                    TYPE_USER_ENTITLEMENT,
                    (isExternal ? "External" : "Internal") + " User Entitlements: " + userId,
                    "+" + addCodes.size() + " added, -" + removeCodes.size() + " removed",
                    null,
                    firmId,
                    userId,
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

    private List<AdminDtos.PendingApprovalItemDto> loadPendingExternalUserBundles(
            IasUserPrincipal caller,
            String firmFilter
    ) {
        Map<String, List<AdminDtos.DataGroupAssignmentDto>> assignmentsByUser = new LinkedHashMap<>();
        Map<String, String> firmByUser = new LinkedHashMap<>();
        Map<String, Set<String>> makersByUser = new LinkedHashMap<>();

        for (AssignmentSummary row : dataGroupAssignmentRepository.findPendingAssignmentSummaries()) {
            if (!"MFE_ADMIN_EXT".equalsIgnoreCase(row.assignedByRole())) {
                continue;
            }
            if (row.userId() == null || row.userId().isBlank()) {
                continue;
            }
            if (firmFilter != null && !firmFilter.equalsIgnoreCase(row.externalFirm())) {
                continue;
            }
            AdminDtos.DataGroupAssignmentDto dto = new AdminDtos.DataGroupAssignmentDto(
                    row.id(),
                    row.targetType(),
                    row.userId(),
                    row.externalFirm(),
                    row.dataGroupId(),
                    row.dataGroupName(),
                    row.subsetItemIds() != null ? row.subsetItemIds() : List.of(),
                    row.assignedByRole(),
                    row.status(),
                    row.makerId(),
                    row.checkerId()
            );
            assignmentsByUser.computeIfAbsent(row.userId(), ignored -> new ArrayList<>()).add(dto);
            if (row.externalFirm() != null && !row.externalFirm().isBlank()) {
                firmByUser.putIfAbsent(row.userId(), row.externalFirm());
            }
            if (row.makerId() != null && !row.makerId().isBlank()) {
                makersByUser.computeIfAbsent(row.userId(), ignored -> new LinkedHashSet<>()).add(row.makerId());
            }
        }

        Map<String, AdminDtos.EntitlementSetDiffDto> entDiffByUser = new LinkedHashMap<>();
        List<String> pendingUserIds = userEntitlementRepository.findDistinctPendingUserIds();
        if (!pendingUserIds.isEmpty()) {
            Map<String, List<UserEntitlementSummary>> rowsByUser = new LinkedHashMap<>();
            for (UserEntitlementSummary row : userEntitlementRepository.findSummariesByUserIdIn(pendingUserIds)) {
                rowsByUser.computeIfAbsent(row.userId(), ignored -> new ArrayList<>()).add(row);
            }
            for (String userId : pendingUserIds) {
                List<UserEntitlementSummary> userRows = rowsByUser.getOrDefault(userId, List.of());
                List<UserEntitlementSummary> pendingRows = userRows.stream()
                        .filter(r -> "PENDING_APPROVAL".equals(r.status()) || "PENDING_REVOKE".equals(r.status()))
                        .toList();
                if (pendingRows.isEmpty()) {
                    continue;
                }
                String firmId = pendingRows.get(0).firmId();
                if (firmId == null || firmId.isBlank()) {
                    continue; // Internal user managed by GIDA
                }
                if (firmFilter != null && !firmFilter.equalsIgnoreCase(firmId)) {
                    continue;
                }

                List<String> activeCodes = new ArrayList<>();
                List<String> addCodes = new ArrayList<>();
                List<String> removeCodes = new ArrayList<>();
                for (UserEntitlementSummary r : userRows) {
                    if ("ACTIVE".equals(r.status())) {
                        activeCodes.add(r.code());
                    } else if ("PENDING_REVOKE".equals(r.status())) {
                        activeCodes.add(r.code());
                        removeCodes.add(r.code());
                    } else if ("PENDING_APPROVAL".equals(r.status())) {
                        addCodes.add(r.code());
                    }
                }
                entDiffByUser.put(userId, new AdminDtos.EntitlementSetDiffDto(activeCodes, addCodes, removeCodes));
                firmByUser.putIfAbsent(userId, firmId);
                for (UserEntitlementSummary pr : pendingRows) {
                    if (pr.makerId() != null && !pr.makerId().isBlank()) {
                        makersByUser.computeIfAbsent(userId, ignored -> new LinkedHashSet<>()).add(pr.makerId());
                    }
                }
            }
        }

        Set<String> allUserIds = new LinkedHashSet<>();
        allUserIds.addAll(entDiffByUser.keySet());
        allUserIds.addAll(assignmentsByUser.keySet());

        List<AdminDtos.PendingApprovalItemDto> result = new ArrayList<>(allUserIds.size());
        for (String userId : allUserIds) {
            AdminDtos.EntitlementSetDiffDto entDiff = entDiffByUser.get(userId);
            List<AdminDtos.DataGroupAssignmentDto> userAssignments =
                    assignmentsByUser.getOrDefault(userId, List.of());
            String firmId = firmByUser.get(userId);
            Set<String> makers = makersByUser.getOrDefault(userId, Set.of());
            String primaryMaker = makers.isEmpty() ? "unknown" : makers.iterator().next();
            boolean selfBlocked = makers.stream().anyMatch(m -> caller.loginId().equalsIgnoreCase(m));

            List<String> summaryParts = new ArrayList<>();
            if (entDiff != null) {
                summaryParts.add(
                        "Entitlements (+" + entDiff.proposedAddCodes().size()
                                + ", -" + entDiff.proposedRemoveCodes().size() + ")"
                );
            }
            if (!userAssignments.isEmpty()) {
                int dgCount = userAssignments.size();
                summaryParts.add(dgCount + " Data Group subset" + (dgCount == 1 ? "" : "s"));
            }

            result.add(new AdminDtos.PendingApprovalItemDto(
                    "USER_BUNDLE:" + userId,
                    TYPE_USER_BUNDLE,
                    "External User Changes: " + userId,
                    String.join(" · ", summaryParts),
                    null,
                    firmId,
                    userId,
                    "PENDING_APPROVAL",
                    primaryMaker,
                    selfBlocked,
                    null,
                    entDiff,
                    null,
                    userAssignments.isEmpty() ? null : userAssignments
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
            String makerId = firmEntitlementRepository.findSummariesByFirmId(firmId).stream()
                    .filter(s -> "PENDING_APPROVAL".equals(s.status()))
                    .map(FirmEntitlementSummary::makerId)
                    .findFirst()
                    .orElseThrow(() -> AdminProblemException.notFound(
                            "pending-approval-not-found",
                            "No pending firm ceiling approval found for '" + firmId + "'"
                    ));
            return new ResolvedTarget("FIRM_ENT:" + firmId, TYPE_FIRM_CEILING, firmId, makerId, firmId, false);
        }

        if (trimmed.startsWith("USER_BUNDLE:")) {
            String userId = trimmed.substring("USER_BUNDLE:".length());
            return resolveExternalUserBundleTarget(userId);
        }

        if (trimmed.startsWith("USER_ENT:")) {
            String userId = trimmed.substring("USER_ENT:".length());
            return resolveUserEntitlementTarget(userId);
        }

        String bareId = trimmed.startsWith("DG:")
                ? trimmed.substring("DG:".length())
                : (trimmed.startsWith("ASN:") ? trimmed.substring("ASN:".length()) : trimmed);

        Optional<DataGroupSummary> dgOpt =
                dataGroupRepository.findByIdAndStatusAndActiveTrue(bareId, "PENDING_APPROVAL");
        if (dgOpt.isPresent()) {
            DataGroupSummary dg = dgOpt.get();
            return new ResolvedTarget(dg.id(), TYPE_DATA_GROUP, dg.id(), dg.makerId(), dg.targetFirmId(), false);
        }

        Optional<AssignmentSummary> asnOpt = dataGroupAssignmentRepository.findPendingSummaryById(bareId);
        if (asnOpt.isPresent()) {
            AssignmentSummary asn = asnOpt.get();
            return new ResolvedTarget(
                    asn.id(),
                    TYPE_ASSIGNMENT,
                    asn.id(),
                    asn.makerId(),
                    asn.externalFirm(),
                    "MFE_ADMIN_EXT".equalsIgnoreCase(asn.assignedByRole())
            );
        }

        boolean hasPendingUserEntitlements = userEntitlementRepository.findSummariesByUserId(bareId).stream()
                .anyMatch(s -> "PENDING_APPROVAL".equals(s.status()) || "PENDING_REVOKE".equals(s.status()));
        if (hasPendingUserEntitlements) {
            return resolveUserEntitlementTarget(bareId);
        }

        throw AdminProblemException.notFound(
                "pending-approval-not-found",
                "Pending approval record '" + rawRecordId + "' was not found"
        );
    }

    private ResolvedTarget resolveExternalUserBundleTarget(String userId) {
        List<UserEntitlementSummary> pendingEnts = userEntitlementRepository.findSummariesByUserId(userId).stream()
                .filter(s -> ("PENDING_APPROVAL".equals(s.status()) || "PENDING_REVOKE".equals(s.status()))
                        && s.firmId() != null && !s.firmId().isBlank())
                .toList();
        List<AssignmentSummary> pendingAsns =
                dataGroupAssignmentRepository.findPendingExtUserAssignments(userId);

        if (pendingEnts.isEmpty() && pendingAsns.isEmpty()) {
            throw AdminProblemException.notFound(
                    "pending-approval-not-found",
                    "No pending external user changes found for '" + userId + "'"
            );
        }

        String firmId = !pendingEnts.isEmpty()
                ? pendingEnts.get(0).firmId()
                : pendingAsns.get(0).externalFirm();
        String makerId = !pendingEnts.isEmpty()
                ? pendingEnts.get(0).makerId()
                : pendingAsns.get(0).makerId();

        return new ResolvedTarget(
                "USER_BUNDLE:" + userId,
                TYPE_USER_BUNDLE,
                userId,
                makerId,
                firmId,
                true
        );
    }

    private ResolvedTarget resolveUserEntitlementTarget(String userId) {
        return userEntitlementRepository.findSummariesByUserId(userId).stream()
                .filter(s -> "PENDING_APPROVAL".equals(s.status()) || "PENDING_REVOKE".equals(s.status()))
                .findFirst()
                .map(s -> {
                    String firmId = s.firmId();
                    boolean isExternal = firmId != null && !firmId.isBlank();
                    return new ResolvedTarget(
                            "USER_ENT:" + userId,
                            TYPE_USER_ENTITLEMENT,
                            userId,
                            s.makerId(),
                            firmId,
                            isExternal
                    );
                })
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
            case TYPE_ASSIGNMENT, TYPE_USER_ENTITLEMENT, TYPE_USER_BUNDLE -> {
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

    private DataGroupSummary loadDataGroupSummaryOrThrow(String id) {
        return dataGroupRepository.findProjectedById(id)
                .orElseThrow(() -> AdminProblemException.notFound("data-group-not-found", "Data Group '" + id + "' not found"));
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
