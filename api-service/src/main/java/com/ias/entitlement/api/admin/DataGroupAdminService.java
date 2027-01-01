package com.ias.entitlement.api.admin;

import com.ias.entitlement.api.entity.DataGroupEntity;
import com.ias.entitlement.api.entity.FirmSettingsEntity;
import com.ias.entitlement.api.repository.DataGroupAssignmentRepository;
import com.ias.entitlement.api.repository.DataGroupItemRepository;
import com.ias.entitlement.api.repository.DataGroupRepository;
import com.ias.entitlement.api.repository.DataGroupRepository.DataGroupSummary;
import com.ias.entitlement.api.repository.FirmSettingsRepository;
import com.ias.entitlement.api.security.IasUserPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Generic, region-agnostic Data Group lifecycle administration ({@code MFE_ADMIN_BIZ} authoring of
 * Product, Issuing Agency, and Dealer collections as Generic Templates or Firm-Specific groups,
 * versioned draft edits {@code vN -> vN+1}, {@code PENDING_APPROVAL}-only deletion, deactivation,
 * and role-scoped listing).
 */
@Service
public class DataGroupAdminService {

    private static final List<String> CANONICAL_STATIC_TYPE_ORDER =
            List.of("PRODUCT", "ISSUING_AGENCY", "DEALER");
    public static final int MIN_SEARCH_QUERY_LENGTH = 3;
    public static final int MAX_SEARCH_RESULTS = 50;

    private final DataGroupRepository dataGroupRepository;
    private final DataGroupItemRepository dataGroupItemRepository;
    private final DataGroupAssignmentRepository dataGroupAssignmentRepository;
    private final FirmSettingsRepository firmSettingsRepository;
    private final StaticDataProvider staticDataProvider;
    private final AuditLogService auditLogService;
    private final RegionEvaluationService regionEvaluationService;

    public DataGroupAdminService(
            DataGroupRepository dataGroupRepository,
            DataGroupItemRepository dataGroupItemRepository,
            DataGroupAssignmentRepository dataGroupAssignmentRepository,
            FirmSettingsRepository firmSettingsRepository,
            StaticDataProvider staticDataProvider,
            AuditLogService auditLogService,
            RegionEvaluationService regionEvaluationService
    ) {
        this.dataGroupRepository = dataGroupRepository;
        this.dataGroupItemRepository = dataGroupItemRepository;
        this.dataGroupAssignmentRepository = dataGroupAssignmentRepository;
        this.firmSettingsRepository = firmSettingsRepository;
        this.staticDataProvider = staticDataProvider;
        this.auditLogService = auditLogService;
        this.regionEvaluationService = regionEvaluationService;
    }

    public List<AdminDtos.DataGroupDto> listDataGroups(IasUserPrincipal caller) {
        return listDataGroups(caller, null, null);
    }

    public List<AdminDtos.DataGroupDto> listDataGroups(
            IasUserPrincipal caller,
            String staticDataTypeFilter
    ) {
        return listDataGroups(caller, staticDataTypeFilter, null);
    }

    public List<AdminDtos.DataGroupDto> listDataGroups(
            IasUserPrincipal caller,
            String staticDataTypeFilter,
            String query
    ) {
        String callerRole = caller.role() == null ? "" : caller.role().toUpperCase(Locale.ROOT);
        String normalizedStaticDataType = (staticDataTypeFilter == null || staticDataTypeFilter.isBlank())
                ? null
                : StaticDataProvider.normalizeAndValidateType(staticDataTypeFilter);
        String normalizedQueryLower = validateOptionalSearchQuery(query);

        if ("MFE_ADMIN_EXT".equals(callerRole)) {
            List<AdminDtos.DataGroupDto> firmGroups =
                    listFirmAssignedDataGroups(caller.externalFirm(), normalizedStaticDataType);
            if (normalizedQueryLower == null) {
                return firmGroups;
            }
            return firmGroups.stream()
                    .filter(dto -> matchesDataGroupQuery(dto, normalizedQueryLower))
                    .limit(MAX_SEARCH_RESULTS)
                    .toList();
        }

        List<DataGroupSummary> rows = dataGroupRepository.findActiveSummariesByStatusIn(
                List.of("ACTIVE", "PENDING_APPROVAL")
        );

        Map<String, DataGroupSummary> pendingChildByParentId = new LinkedHashMap<>();
        List<DataGroupSummary> primaryRows = new ArrayList<>();

        for (DataGroupSummary row : rows) {
            if ("PENDING_APPROVAL".equals(row.status()) && row.parentGroupId() != null) {
                pendingChildByParentId.put(row.parentGroupId(), row);
            } else if ("MFE_ADMIN_GIDA".equals(callerRole)) {
                if ("ACTIVE".equals(row.status())) {
                    primaryRows.add(row);
                }
            } else {
                primaryRows.add(row);
            }
        }

        Set<String> allGroupIds = new LinkedHashSet<>();
        for (DataGroupSummary row : primaryRows) {
            allGroupIds.add(row.id());
            DataGroupSummary child = pendingChildByParentId.get(row.id());
            if (child != null) {
                allGroupIds.add(child.id());
            }
        }
        Map<String, List<AdminDtos.DataGroupItemDto>> itemsByGroupId = loadResolvedItemsBatch(allGroupIds);

        var stream = primaryRows.stream()
                .map(row -> toDto(row, pendingChildByParentId.get(row.id()), itemsByGroupId))
                .filter(dto -> normalizedStaticDataType == null
                        || containsStaticDataType(dto, normalizedStaticDataType));

        if (normalizedQueryLower != null) {
            return stream
                    .filter(dto -> matchesDataGroupQuery(dto, normalizedQueryLower))
                    .limit(MAX_SEARCH_RESULTS)
                    .toList();
        }
        return stream.toList();
    }

    public Optional<AdminDtos.DataGroupDto> findById(String id) {
        return dataGroupRepository.findSummaryById(id).map(row -> {
            Optional<DataGroupSummary> childOpt = dataGroupRepository.findPendingChildSummary(row.id());
            Set<String> groupIds = new LinkedHashSet<>();
            groupIds.add(row.id());
            childOpt.ifPresent(c -> groupIds.add(c.id()));
            Map<String, List<AdminDtos.DataGroupItemDto>> itemsByGroupId = loadResolvedItemsBatch(groupIds);
            return toDto(row, childOpt.orElse(null), itemsByGroupId);
        });
    }

    @Transactional
    public AdminDtos.DataGroupDto createDataGroup(
            IasUserPrincipal caller,
            AdminDtos.DataGroupUpsertRequest request
    ) {
        requireBizAdmin(caller);
        ValidatedInput input = validateUpsertInput(request, null, false);

        String baseCode = generateUniqueGroupCode();
        DataGroupEntity entity = new DataGroupEntity(
                baseCode,
                baseCode,
                1,
                null,
                input.name(),
                input.dataScope().name(),
                input.isReusable(),
                input.targetFirmId(),
                "PENDING_APPROVAL",
                true,
                caller.loginId(),
                null
        );
        populateGroupItems(entity, input.items());
        dataGroupRepository.saveAndFlush(entity);

        auditLogService.logAdminAction(
                caller,
                "CREATE_DATA_GROUP",
                baseCode,
                input.targetFirmId(),
                Map.of(
                        "groupCode", baseCode,
                        "version", 1,
                        "dataScope", input.dataScope().name(),
                        "isReusable", input.isReusable(),
                        "status", "PENDING_APPROVAL",
                        "itemCount", input.items().size()
                )
        );

        return findById(baseCode).orElseThrow();
    }

    @Transactional
    public AdminDtos.DataGroupDto updateDataGroup(
            IasUserPrincipal caller,
            String id,
            AdminDtos.DataGroupUpsertRequest request
    ) {
        requireBizAdmin(caller);
        DataGroupSummary existing = dataGroupRepository.findSummaryById(id)
                .filter(DataGroupSummary::active)
                .orElseThrow(() -> AdminProblemException.notFound(
                        "data-group-not-found",
                        "Active Data Group '" + id + "' was not found"
                ));

        DataGroupScope existingScope = DataGroupScope.fromString(existing.normalizedDataScope());
        boolean scopeLocked = existing.isScopeLocked();
        ValidatedInput input = validateUpsertInput(request, existingScope, scopeLocked);

        if ("PENDING_APPROVAL".equals(existing.status())) {
            DataGroupEntity draftEntity = dataGroupRepository.findById(existing.id()).orElseThrow();
            applyDraftUpdates(draftEntity, input, caller.loginId());
            dataGroupRepository.saveAndFlush(draftEntity);

            auditLogService.logAdminAction(
                    caller,
                    "UPDATE_DATA_GROUP_DRAFT",
                    existing.id(),
                    input.targetFirmId(),
                    Map.of(
                            "groupCode", existing.groupCode(),
                            "version", existing.version(),
                            "dataScope", input.dataScope().name(),
                            "isReusable", input.isReusable(),
                            "status", "PENDING_APPROVAL",
                            "itemCount", input.items().size()
                    )
            );
            return findById(existing.id()).orElseThrow();
        }

        if (!"ACTIVE".equals(existing.status())) {
            throw AdminProblemException.conflict(
                    "invalid-data-group-state",
                    "Cannot edit Data Group '" + id + "' in status " + existing.status()
            );
        }

        Optional<DataGroupSummary> existingDraftOpt = dataGroupRepository.findPendingChildSummary(existing.id());
        String draftId;
        int draftVersion;

        if (existingDraftOpt.isPresent()) {
            DataGroupSummary draft = existingDraftOpt.get();
            draftId = draft.id();
            draftVersion = draft.version();
            DataGroupEntity draftEntity = dataGroupRepository.findById(draftId).orElseThrow();
            applyDraftUpdates(draftEntity, input, caller.loginId());
            dataGroupRepository.saveAndFlush(draftEntity);
        } else {
            draftVersion = dataGroupRepository.findMaxVersionByGroupCode(existing.groupCode()) + 1;
            String candidateId = existing.groupCode() + "_V" + draftVersion;
            draftId = dataGroupRepository.existsById(candidateId)
                    ? candidateId + "_" + UUID.randomUUID().toString().substring(0, 4).toUpperCase(Locale.ROOT)
                    : candidateId;

            DataGroupEntity draftEntity = new DataGroupEntity(
                    draftId,
                    existing.groupCode(),
                    draftVersion,
                    existing.id(),
                    input.name(),
                    input.dataScope().name(),
                    input.isReusable(),
                    input.targetFirmId(),
                    "PENDING_APPROVAL",
                    true,
                    caller.loginId(),
                    null
            );
            populateGroupItems(draftEntity, input.items());
            dataGroupRepository.saveAndFlush(draftEntity);
        }

        auditLogService.logAdminAction(
                caller,
                "EDIT_DATA_GROUP_VERSION_DRAFT",
                draftId,
                input.targetFirmId(),
                Map.of(
                        "activeGroupId", existing.id(),
                        "activeVersion", existing.version(),
                        "draftVersion", draftVersion,
                        "dataScope", input.dataScope().name(),
                        "isReusable", input.isReusable(),
                        "status", "PENDING_APPROVAL",
                        "itemCount", input.items().size()
                )
        );

        return findById(draftId).orElseThrow();
    }

    @Transactional
    public void deleteDataGroup(IasUserPrincipal caller, String id) {
        requireBizAdmin(caller);
        DataGroupSummary row = dataGroupRepository.findSummaryById(id)
                .orElseThrow(() -> AdminProblemException.notFound(
                        "data-group-not-found",
                        "Data Group '" + id + "' was not found"
                ));

        if (!"PENDING_APPROVAL".equals(row.status())) {
            throw AdminProblemException.conflict(
                    "delete-approved-data-group-conflict",
                    "Hard delete is permitted only while a Data Group is in PENDING_APPROVAL (current status: "
                            + row.status() + ")"
            );
        }

        DataGroupEntity entity = dataGroupRepository.findById(id).orElseThrow();
        dataGroupRepository.delete(entity);
        dataGroupRepository.flush();

        auditLogService.logAdminAction(
                caller,
                "DELETE_DATA_GROUP",
                id,
                row.targetFirmId(),
                Map.of("groupCode", row.groupCode(), "version", row.version())
        );
    }

    @Transactional
    public AdminDtos.DataGroupDto deactivateDataGroup(IasUserPrincipal caller, String id) {
        requireBizAdmin(caller);
        DataGroupSummary row = dataGroupRepository.findSummaryById(id)
                .orElseThrow(() -> AdminProblemException.notFound(
                        "data-group-not-found",
                        "Data Group '" + id + "' was not found"
                ));

        dataGroupRepository.deactivateGroupAndPendingDrafts(id);

        auditLogService.logAdminAction(
                caller,
                "DEACTIVATE_DATA_GROUP",
                id,
                row.targetFirmId(),
                Map.of("groupCode", row.groupCode(), "version", row.version(), "isActive", false)
        );

        return findById(id).orElseThrow();
    }

    public List<AdminDtos.DataGroupItemDto> loadResolvedItems(String dataGroupId) {
        return loadResolvedItemsBatch(List.of(dataGroupId)).getOrDefault(dataGroupId, List.of());
    }

    public Map<String, List<AdminDtos.DataGroupItemDto>> loadResolvedItemsBatch(Collection<String> dataGroupIds) {
        if (dataGroupIds == null || dataGroupIds.isEmpty()) {
            return Map.of();
        }
        List<DataGroupItemRepository.GroupItemSummary> rawRows =
                dataGroupItemRepository.findSummariesByDataGroupIdIn(dataGroupIds);
        if (rawRows.isEmpty()) {
            return Map.of();
        }

        Map<String, Set<String>> idsByType = new LinkedHashMap<>();
        for (DataGroupItemRepository.GroupItemSummary row : rawRows) {
            idsByType.computeIfAbsent(row.staticDataType(), ignored -> new LinkedHashSet<>())
                    .add(row.staticDataId());
        }

        Map<String, Map<String, AdminDtos.StaticDataItemDto>> resolvedByType = new LinkedHashMap<>();
        for (Map.Entry<String, Set<String>> entry : idsByType.entrySet()) {
            resolvedByType.put(
                    entry.getKey(),
                    staticDataProvider.findByIds(entry.getKey(), entry.getValue())
            );
        }

        Map<String, List<AdminDtos.DataGroupItemDto>> byGroup = new LinkedHashMap<>();
        for (DataGroupItemRepository.GroupItemSummary row : rawRows) {
            AdminDtos.StaticDataItemDto meta = resolvedByType
                    .getOrDefault(row.staticDataType(), Map.of())
                    .get(row.staticDataId());
            byGroup.computeIfAbsent(row.dataGroupId(), ignored -> new ArrayList<>())
                    .add(new AdminDtos.DataGroupItemDto(
                            row.id(),
                            row.staticDataType(),
                            row.staticDataId(),
                            meta != null ? meta.code() : row.staticDataId(),
                            meta != null ? meta.name() : row.staticDataId(),
                            meta != null ? meta.region() : null
                    ));
        }
        return byGroup;
    }

    public static List<String> resolveStaticDataTypes(List<AdminDtos.DataGroupItemDto> items) {
        if (items == null || items.isEmpty()) {
            return List.of();
        }
        Set<String> present = new LinkedHashSet<>();
        for (AdminDtos.DataGroupItemDto item : items) {
            if (item.staticDataType() != null && !item.staticDataType().isBlank()) {
                present.add(item.staticDataType().trim().toUpperCase(Locale.ROOT));
            }
        }
        List<String> ordered = new ArrayList<>();
        for (String canonical : CANONICAL_STATIC_TYPE_ORDER) {
            if (present.remove(canonical)) {
                ordered.add(canonical);
            }
        }
        ordered.addAll(present);
        return List.copyOf(ordered);
    }

    private List<AdminDtos.DataGroupDto> listFirmAssignedDataGroups(
            String externalFirm,
            String staticDataTypeFilter
    ) {
        if (externalFirm == null || externalFirm.isBlank()) {
            return List.of();
        }
        List<DataGroupSummary> rows = dataGroupAssignmentRepository.findFirmAssignedGroupSummaries(externalFirm);
        List<String> groupIds = rows.stream().map(DataGroupSummary::id).toList();
        Map<String, List<AdminDtos.DataGroupItemDto>> itemsByGroupId = loadResolvedItemsBatch(groupIds);

        return rows.stream()
                .map(r -> toDto(r, null, itemsByGroupId))
                .filter(dto -> staticDataTypeFilter == null
                        || containsStaticDataType(dto, staticDataTypeFilter))
                .toList();
    }

    private static boolean containsStaticDataType(AdminDtos.DataGroupDto dto, String staticDataType) {
        if (dto.staticDataTypes() != null
                && dto.staticDataTypes().stream().anyMatch(t -> staticDataType.equalsIgnoreCase(t))) {
            return true;
        }
        AdminDtos.PendingDraftSummaryDto draft = dto.pendingDraft();
        return draft != null
                && draft.staticDataTypes() != null
                && draft.staticDataTypes().stream().anyMatch(t -> staticDataType.equalsIgnoreCase(t));
    }

    private AdminDtos.DataGroupDto toDto(
            DataGroupSummary row,
            DataGroupSummary pendingChild,
            Map<String, List<AdminDtos.DataGroupItemDto>> itemsByGroupId
    ) {
        List<AdminDtos.DataGroupItemDto> items = itemsByGroupId.getOrDefault(row.id(), List.of());
        List<String> staticDataTypes = resolveStaticDataTypes(items);
        AdminDtos.PendingDraftSummaryDto pendingSummary = null;
        if (pendingChild != null) {
            List<AdminDtos.DataGroupItemDto> draftItems = itemsByGroupId.getOrDefault(pendingChild.id(), List.of());
            pendingSummary = new AdminDtos.PendingDraftSummaryDto(
                    pendingChild.id(),
                    pendingChild.version(),
                    pendingChild.name(),
                    pendingChild.normalizedDataScope(),
                    pendingChild.isScopeLocked(),
                    resolveStaticDataTypes(draftItems),
                    pendingChild.reusable(),
                    pendingChild.targetFirmId(),
                    pendingChild.makerId(),
                    draftItems
            );
        }
        return new AdminDtos.DataGroupDto(
                row.id(),
                row.groupCode(),
                row.version(),
                row.parentGroupId(),
                row.name(),
                row.normalizedDataScope(),
                row.isScopeLocked(),
                staticDataTypes,
                row.reusable(),
                row.targetFirmId(),
                row.status(),
                row.active(),
                row.makerId(),
                row.checkerId(),
                items,
                pendingSummary != null,
                pendingSummary
        );
    }

    private String generateUniqueGroupCode() {
        for (int attempt = 0; attempt < 5; attempt++) {
            String candidate = "DG_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
            if (!dataGroupRepository.existsById(candidate)) {
                return candidate;
            }
        }
        return "DG_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
    }

    private static void applyDraftUpdates(DataGroupEntity entity, ValidatedInput input, String makerId) {
        entity.setName(input.name());
        entity.setDataScope(input.dataScope().name());
        entity.setReusable(input.isReusable());
        entity.setTargetFirmId(input.targetFirmId());
        entity.setMakerId(makerId);
        entity.clearItems();
        populateGroupItems(entity, input.items());
    }

    private static void populateGroupItems(DataGroupEntity entity, List<AdminDtos.DataGroupItemInput> items) {
        for (AdminDtos.DataGroupItemInput item : items) {
            String itemId = "DGI-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase(Locale.ROOT);
            entity.addItem(itemId, item.staticDataType(), item.staticDataId());
        }
    }

    private ValidatedInput validateUpsertInput(
            AdminDtos.DataGroupUpsertRequest req,
            DataGroupScope existingScope,
            boolean scopeLocked
    ) {
        if (req == null || req.name() == null || req.name().isBlank()) {
            throw AdminProblemException.badRequest("missing-data-group-name", "Data Group name is required");
        }
        if (req.items() == null || req.items().isEmpty()) {
            throw AdminProblemException.badRequest(
                    "empty-data-group-items",
                    "Data Group must include at least one Static Data item"
            );
        }

        DataGroupScope resolvedScope;
        if (scopeLocked && existingScope != null) {
            if (req.dataScope() != null && !req.dataScope().isBlank()) {
                DataGroupScope requestedScope = DataGroupScope.fromString(req.dataScope());
                if (requestedScope != existingScope) {
                    throw AdminProblemException.conflict(
                            "data-group-scope-immutable",
                            "Data Group scope '" + existingScope.name()
                                    + "' is immutable after Checker confirmation and cannot be changed to '"
                                    + requestedScope.name() + "'"
                    );
                }
            }
            resolvedScope = existingScope;
        } else if (req.dataScope() != null && !req.dataScope().isBlank()) {
            resolvedScope = DataGroupScope.fromString(req.dataScope());
            List<DataGroupScope> allowedScopes = regionEvaluationService.allowedCreationScopes();
            if (!allowedScopes.contains(resolvedScope)) {
                throw AdminProblemException.badRequest(
                        "data-group-scope-disabled-by-flag",
                        "Data Group scope '" + resolvedScope.name()
                                + "' is not enabled by feature flags (allowed: " + allowedScopes + ")"
                );
            }
        } else if (existingScope != null) {
            resolvedScope = existingScope;
        } else {
            resolvedScope = DataGroupScope.inferFromItems(req.items());
        }

        Set<String> seenKeys = new LinkedHashSet<>();
        List<AdminDtos.DataGroupItemInput> normalizedItems = new ArrayList<>();

        for (AdminDtos.DataGroupItemInput raw : req.items()) {
            if (raw == null) {
                throw AdminProblemException.badRequest(
                        "invalid-static-data-item",
                        "Data Group item entry cannot be null"
                );
            }
            String type = StaticDataProvider.normalizeAndValidateType(raw.staticDataType());
            if (!resolvedScope.allowsStaticDataType(type)) {
                throw AdminProblemException.badRequest(
                        "item-excluded-by-data-group-scope",
                        "Static Data item type '" + type
                                + "' is not permitted in a Data Group with scope " + resolvedScope.name()
                );
            }
            AdminDtos.StaticDataItemDto staticItem = staticDataProvider.findById(type, raw.staticDataId())
                    .orElseThrow(() -> AdminProblemException.badRequest(
                            "unknown-static-data-item",
                            "Static Data item '" + raw.staticDataId() + "' of type " + type + " does not exist"
                    ));
            String dedupKey = type + ":" + staticItem.id();
            if (seenKeys.add(dedupKey)) {
                normalizedItems.add(new AdminDtos.DataGroupItemInput(type, staticItem.id()));
            }
        }

        String rawTargetFirm = req.targetFirmId() == null ? "" : req.targetFirmId().trim();
        String targetFirmId = null;
        boolean isReusable = true;

        if (!rawTargetFirm.isEmpty()) {
            String resolvedFirmId = firmSettingsRepository.findByFirmIdIgnoreCaseAndActiveTrue(rawTargetFirm)
                    .map(FirmSettingsEntity::getFirmId)
                    .orElseThrow(() -> AdminProblemException.badRequest(
                            "unknown-target-firm",
                            "Target Client firm '" + rawTargetFirm + "' does not exist or is inactive"
                    ));
            AdminDtos.DataGroupVisibilityPolicyDto firmPolicy =
                    regionEvaluationService.evaluatePolicyForFirm(resolvedFirmId);
            if (!regionEvaluationService.isScopeCompatibleWithPolicy(resolvedScope, firmPolicy)) {
                throw AdminProblemException.badRequest(
                        "scope-incompatible-with-firm-region",
                        "Data Group scope '" + resolvedScope.name()
                                + "' is not compatible with Client firm '" + resolvedFirmId
                                + "' region '" + firmPolicy.region()
                                + "' (visible types: " + firmPolicy.visibleStaticDataTypes() + ")"
                );
            }
            targetFirmId = resolvedFirmId;
            isReusable = false;
        }

        return new ValidatedInput(
                req.name().trim(),
                resolvedScope,
                isReusable,
                targetFirmId,
                normalizedItems
        );
    }

    private static void requireBizAdmin(IasUserPrincipal caller) {
        if (!"MFE_ADMIN_BIZ".equalsIgnoreCase(caller.role())) {
            throw AdminProblemException.forbidden(
                    "biz-admin-required",
                    "Only MFE_ADMIN_BIZ is authorized to author, edit, delete, or deactivate Data Groups"
            );
        }
    }

    private static String validateOptionalSearchQuery(String query) {
        if (query == null) {
            return null;
        }
        String trimmed = query.trim();
        if (trimmed.length() < MIN_SEARCH_QUERY_LENGTH) {
            throw AdminProblemException.badRequest(
                    "search-query-too-short",
                    "Search parameter 'q' must be at least " + MIN_SEARCH_QUERY_LENGTH + " characters"
            );
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    private static boolean matchesDataGroupQuery(AdminDtos.DataGroupDto dto, String qLower) {
        if (containsIgnoreCase(dto.id(), qLower)) return true;
        if (containsIgnoreCase(dto.groupCode(), qLower)) return true;
        if (containsIgnoreCase(dto.name(), qLower)) return true;
        if (matchesTypesQuery(dto.staticDataTypes(), qLower)) return true;
        if (containsIgnoreCase(dto.targetFirmId(), qLower)) return true;
        if (containsIgnoreCase(dto.makerId(), qLower)) return true;
        if (containsIgnoreCase(dto.checkerId(), qLower)) return true;
        if (matchesItemsQuery(dto.items(), qLower)) return true;

        AdminDtos.PendingDraftSummaryDto draft = dto.pendingDraft();
        if (draft != null) {
            if (containsIgnoreCase(draft.draftId(), qLower)) return true;
            if (containsIgnoreCase(draft.name(), qLower)) return true;
            if (matchesTypesQuery(draft.staticDataTypes(), qLower)) return true;
            if (containsIgnoreCase(draft.targetFirmId(), qLower)) return true;
            if (containsIgnoreCase(draft.makerId(), qLower)) return true;
            if (matchesItemsQuery(draft.items(), qLower)) return true;
        }
        return false;
    }

    private static boolean matchesTypesQuery(List<String> types, String qLower) {
        if (types == null) {
            return false;
        }
        for (String t : types) {
            if (containsIgnoreCase(t, qLower)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesItemsQuery(List<AdminDtos.DataGroupItemDto> items, String qLower) {
        if (items == null) {
            return false;
        }
        for (AdminDtos.DataGroupItemDto item : items) {
            if (containsIgnoreCase(item.code(), qLower)
                    || containsIgnoreCase(item.name(), qLower)
                    || containsIgnoreCase(item.staticDataId(), qLower)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsIgnoreCase(String value, String needleLower) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needleLower);
    }

    private record ValidatedInput(
            String name,
            DataGroupScope dataScope,
            boolean isReusable,
            String targetFirmId,
            List<AdminDtos.DataGroupItemInput> items
    ) {
    }
}
