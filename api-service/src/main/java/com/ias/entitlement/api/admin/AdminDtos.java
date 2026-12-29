package com.ias.entitlement.api.admin;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Immutable Java 25 DTO records for Phase 1.1 Admin REST APIs.
 */
public final class AdminDtos {

    private AdminDtos() {
    }

    // --- 1. Static Data ---
    public record StaticDataItemDto(
            String id,
            String code,
            String name,
            String region,
            boolean active,
            Map<String, Object> attributes
    ) {
    }

    // --- 2. Catalog: Workflows & Entitlement Definitions ---
    public record EntitlementDefinitionDto(
            String entitlementId,
            String workflowId,
            String workflowCode,
            String workflowName,
            String code,
            String action,
            String description,
            boolean active
    ) {
    }

    public record EntitlementCatalogResponse(
            List<EntitlementDefinitionDto> entitlements,
            Map<String, List<String>> eemsGroupDelegableActions
    ) {
    }

    // --- 3. User & Firm Directory / Typeahead Search ---
    public record UserDirectoryRecord(
            String loginId,
            String firstName,
            String lastName,
            String email,
            String userType,
            String functionalUnit,
            String externalFirm,
            String region,
            String role,
            List<String> eemsGroups
    ) {
    }

    public record UserSearchResultDto(
            String loginId,
            String firstName,
            String lastName,
            String email,
            String userType,
            String functionalUnit,
            String externalFirm,
            String firmName,
            String region,
            String role,
            List<String> eemsGroups,
            boolean isDisabled,
            List<String> currentEntitlements,
            List<String> pendingEntitlements,
            List<String> pendingRemovals
    ) {
    }

    public record FirmSummaryDto(
            String firmId,
            String name,
            String firmName,
            String region,
            String eemsGroup,
            boolean makerCheckerEnabled,
            boolean active,
            String updatedBy,
            Instant updatedAt
    ) {
    }

    // --- 4. Data Groups ---
    public record DataGroupItemDto(
            String id,
            String staticDataType,
            String staticDataId,
            String code,
            String name,
            String region
    ) {
    }

    public record DataGroupItemInput(
            String staticDataType,
            String staticDataId
    ) {
    }

    public record DataGroupUpsertRequest(
            String groupCode,
            String name,
            String region,
            String groupType,
            Boolean isReusable,
            String targetFirmId,
            Boolean allowsDirectIssuance,
            Boolean placingDealerRestricted,
            List<DataGroupItemInput> items
    ) {
    }

    public record PendingDraftSummaryDto(
            String draftId,
            int version,
            String name,
            String groupType,
            String staticDataType,
            boolean isReusable,
            String targetFirmId,
            boolean allowsDirectIssuance,
            boolean placingDealerRestricted,
            String makerId,
            List<DataGroupItemDto> items
    ) {
    }

    public record DataGroupDto(
            String id,
            String groupCode,
            int version,
            String parentGroupId,
            String name,
            String region,
            String groupType,
            String staticDataType,
            boolean isReusable,
            String targetFirmId,
            boolean allowsDirectIssuance,
            boolean placingDealerRestricted,
            String status,
            boolean isActive,
            String makerId,
            String checkerId,
            List<DataGroupItemDto> items,
            boolean hasPendingEdit,
            PendingDraftSummaryDto pendingDraft
    ) {
    }

    // --- 5. Firm Settings, Ceilings, User Entitlements & Assignments ---
    public record UpdateFirmSettingsRequest(
            Boolean makerCheckerEnabled
    ) {
    }

    public record FirmEntitlementsResponse(
            String firmId,
            String firmName,
            String region,
            String eemsGroup,
            boolean makerCheckerEnabled,
            List<String> eemsCeilingCodes,
            List<String> activeEntitlements,
            List<String> pendingAdditions,
            List<String> pendingRemovals,
            String pendingMakerId
    ) {
    }

    public record UpdateEntitlementsRequest(
            List<String> entitlementCodes
    ) {
    }

    public record UserEntitlementsResponse(
            String userId,
            String firstName,
            String lastName,
            String email,
            String userType,
            String externalFirm,
            String region,
            String role,
            boolean isDisabled,
            boolean makerCheckerRequired,
            List<String> assignableCodes,
            List<String> activeEntitlements,
            List<String> pendingEntitlements,
            List<String> pendingRemovals,
            String pendingMakerId,
            List<String> eemsGroups,
            Map<String, List<String>> eemsEntitlements
    ) {
    }

    public record DataGroupAssignmentRequest(
            String targetType,
            String userId,
            String externalFirm,
            String dataGroupId,
            List<String> subsetItemIds
    ) {
    }

    public record DataGroupAssignmentDto(
            String id,
            String targetType,
            String userId,
            String externalFirm,
            String dataGroupId,
            String dataGroupName,
            String region,
            List<String> subsetItemIds,
            String status,
            String makerId,
            String checkerId
    ) {
    }

    public record DisableUserResponse(
            String userId,
            String externalFirm,
            boolean isDisabled,
            String disabledBy,
            Instant disabledAt
    ) {
    }

    // --- 6. Pending Approvals & Side-by-Side Diff ---
    public record DataGroupDiffDto(
            DataGroupSnapshotDto activeVersion,
            DataGroupSnapshotDto proposedVersion,
            List<DataGroupItemDto> addedItems,
            List<DataGroupItemDto> removedItems,
            List<DataGroupItemDto> unchangedItems
    ) {
    }

    public record DataGroupSnapshotDto(
            String id,
            int version,
            String name,
            String region,
            String groupType,
            String staticDataType,
            boolean isReusable,
            String targetFirmId,
            boolean allowsDirectIssuance,
            boolean placingDealerRestricted,
            List<DataGroupItemDto> items
    ) {
    }

    public record EntitlementSetDiffDto(
            List<String> currentActiveCodes,
            List<String> proposedAddCodes,
            List<String> proposedRemoveCodes
    ) {
    }

    public record PendingApprovalItemDto(
            String recordId,
            String entityType,
            String title,
            String summary,
            String region,
            String targetFirm,
            String targetUserId,
            String status,
            String makerId,
            boolean selfApprovalBlocked,
            DataGroupDiffDto dataGroupDiff,
            EntitlementSetDiffDto entitlementDiff,
            DataGroupAssignmentDto assignmentDetail
    ) {
    }

    public record ApprovalActionResponse(
            String recordId,
            String entityType,
            String action,
            String newStatus,
            String actorId
    ) {
    }
}
