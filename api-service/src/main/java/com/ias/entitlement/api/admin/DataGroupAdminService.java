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

    private final JdbcClient jdbcClient;
    private final StaticDataProvider staticDataProvider;
    private final AuditLogService auditLogService;
    private final RegionEvaluationService regionEvaluationService;

    public DataGroupAdminService(
            JdbcClient jdbcClient,
            StaticDataProvider staticDataProvider,
            AuditLogService auditLogService,
            RegionEvaluationService regionEvaluationService
    ) {
        this.jdbcClient = jdbcClient;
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

        List<DbDataGroupRow> rows = jdbcClient.sql("""
                SELECT id, group_code, version, parent_group_id, name,
                       data_scope, is_reusable, target_firm_id,
                       status, is_active, maker_id, checker_id
                FROM mfe_data_groups
                WHERE is_active = true
                  AND status IN ('ACTIVE', 'PENDING_APPROVAL')
                ORDER BY group_code, version
                """)
                .query(this::mapGroupRow)
                .list();

        Map<String, DbDataGroupRow> pendingChildByParentId = new LinkedHashMap<>();
        List<DbDataGroupRow> primaryRows = new ArrayList<>();

        for (DbDataGroupRow row : rows) {
            if ("PENDING_APPROVAL".equals(row.status()) && row.parentGroupId() != null) {
                pendingChildByParentId.put(row.parentGroupId(), row);
            } else if ("MFE_ADMIN_GIDA".equals(callerRole)) {
                // GIDA assigns only approved (ACTIVE) Data Groups
                if ("ACTIVE".equals(row.status())) {
                    primaryRows.add(row);
                }
            } else {
                primaryRows.add(row);
            }
        }

        var stream = primaryRows.stream()
                .map(row -> toDto(row, pendingChildByParentId.get(row.id())))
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
        return findRowById(id).map(row -> {
            Optional<DbDataGroupRow> childOpt = findPendingChildDraft(row.id());
            return toDto(row, childOpt.orElse(null));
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

        jdbcClient.sql("""
                INSERT INTO mfe_data_groups
                    (id, group_code, version, parent_group_id, name,
                     data_scope, is_reusable, target_firm_id,
                     status, is_active, maker_id, checker_id)
                VALUES
                    (:id, :groupCode, 1, NULL, :name,
                     :dataScope, :isReusable, :targetFirmId,
                     'PENDING_APPROVAL', true, :makerId, NULL)
                """)
                .param("id", baseCode)
                .param("groupCode", baseCode)
                .param("name", input.name())
                .param("dataScope", input.dataScope().name())
                .param("isReusable", input.isReusable())
                .param("targetFirmId", input.targetFirmId())
                .param("makerId", caller.loginId())
                .update();

        insertGroupItems(baseCode, input.items());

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
        DbDataGroupRow existing = findRowById(id)
                .filter(DbDataGroupRow::isActive)
                .orElseThrow(() -> AdminProblemException.notFound(
                        "data-group-not-found",
                        "Active Data Group '" + id + "' was not found"
                ));

        DataGroupScope existingScope = DataGroupScope.fromString(existing.dataScope());
        boolean scopeLocked = existing.isScopeLocked();
        ValidatedInput input = validateUpsertInput(request, existingScope, scopeLocked);

        if ("PENDING_APPROVAL".equals(existing.status())) {
            // Direct update to an unapproved draft (v1 allows scope change; vN+1 keeps locked scope)
            jdbcClient.sql("""
                    UPDATE mfe_data_groups
                    SET name = :name,
                        data_scope = :dataScope,
                        is_reusable = :isReusable,
                        target_firm_id = :targetFirmId,
                        maker_id = :makerId
                    WHERE id = :id
                    """)
                    .param("name", input.name())
                    .param("dataScope", input.dataScope().name())
                    .param("isReusable", input.isReusable())
                    .param("targetFirmId", input.targetFirmId())
                    .param("makerId", caller.loginId())
                    .param("id", existing.id())
                    .update();

            replaceGroupItems(existing.id(), input.items());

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

        // Editing an ACTIVE Data Group (vN): keep vN untouched & ACTIVE while creating/updating vN+1 draft
        Optional<DbDataGroupRow> existingDraftOpt = findPendingChildDraft(existing.id());
        String draftId;
        int draftVersion;

        if (existingDraftOpt.isPresent()) {
            DbDataGroupRow draft = existingDraftOpt.get();
            draftId = draft.id();
            draftVersion = draft.version();
            jdbcClient.sql("""
                    UPDATE mfe_data_groups
                    SET name = :name,
                        data_scope = :dataScope,
                        is_reusable = :isReusable,
                        target_firm_id = :targetFirmId,
                        maker_id = :makerId
                    WHERE id = :id
                    """)
                    .param("name", input.name())
                    .param("dataScope", input.dataScope().name())
                    .param("isReusable", input.isReusable())
                    .param("targetFirmId", input.targetFirmId())
                    .param("makerId", caller.loginId())
                    .param("id", draftId)
                    .update();

            replaceGroupItems(draftId, input.items());
        } else {
            draftVersion = nextVersionForGroupCode(existing.groupCode());
            String candidateId = existing.groupCode() + "_V" + draftVersion;
            draftId = findRowById(candidateId).isPresent()
                    ? candidateId + "_" + UUID.randomUUID().toString().substring(0, 4).toUpperCase(Locale.ROOT)
                    : candidateId;

            jdbcClient.sql("""
                    INSERT INTO mfe_data_groups
                        (id, group_code, version, parent_group_id, name,
                         data_scope, is_reusable, target_firm_id,
                         status, is_active, maker_id, checker_id)
                    VALUES
                        (:id, :groupCode, :version, :parentGroupId, :name,
                         :dataScope, :isReusable, :targetFirmId,
                         'PENDING_APPROVAL', true, :makerId, NULL)
                    """)
                    .param("id", draftId)
                    .param("groupCode", existing.groupCode())
                    .param("version", draftVersion)
                    .param("parentGroupId", existing.id())
                    .param("name", input.name())
                    .param("dataScope", input.dataScope().name())
                    .param("isReusable", input.isReusable())
                    .param("targetFirmId", input.targetFirmId())
                    .param("makerId", caller.loginId())
                    .update();

            insertGroupItems(draftId, input.items());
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
        DbDataGroupRow row = findRowById(id)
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

        jdbcClient.sql("DELETE FROM mfe_data_group_items WHERE data_group_id = :id")
                .param("id", id)
                .update();
        jdbcClient.sql("DELETE FROM mfe_data_groups WHERE id = :id")
                .param("id", id)
                .update();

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
        DbDataGroupRow row = findRowById(id)
                .orElseThrow(() -> AdminProblemException.notFound(
                        "data-group-not-found",
                        "Data Group '" + id + "' was not found"
                ));

        jdbcClient.sql("""
                UPDATE mfe_data_groups
                SET is_active = false
                WHERE id = :id OR (parent_group_id = :id AND status = 'PENDING_APPROVAL')
                """)
                .param("id", id)
                .update();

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
        List<RawGroupItemRow> rawRows = jdbcClient.sql("""
                SELECT id, static_data_type, static_data_id
                FROM mfe_data_group_items
                WHERE data_group_id = :dataGroupId
                ORDER BY static_data_type, static_data_id
                """)
                .param("dataGroupId", dataGroupId)
                .query((rs, rowNum) -> new RawGroupItemRow(
                        rs.getString("id"),
                        rs.getString("static_data_type"),
                        rs.getString("static_data_id")
                ))
                .list();

        if (rawRows.isEmpty()) {
            return List.of();
        }

        // Batch-resolve per entity type so future Reference Data clients call each entity endpoint once
        // and IDs never collide across PRODUCT / ISSUING_AGENCY / DEALER.
        Map<String, Set<String>> idsByType = new LinkedHashMap<>();
        for (RawGroupItemRow row : rawRows) {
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

        List<AdminDtos.DataGroupItemDto> resolved = new ArrayList<>(rawRows.size());
        for (RawGroupItemRow row : rawRows) {
            AdminDtos.StaticDataItemDto meta = resolvedByType
                    .getOrDefault(row.staticDataType(), Map.of())
                    .get(row.staticDataId());
            resolved.add(new AdminDtos.DataGroupItemDto(
                    row.id(),
                    row.staticDataType(),
                    row.staticDataId(),
                    meta != null ? meta.code() : row.staticDataId(),
                    meta != null ? meta.name() : row.staticDataId(),
                    meta != null ? meta.region() : null
            ));
        }
        return resolved;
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
        List<DbDataGroupRow> rows = jdbcClient.sql("""
                SELECT DISTINCT g.id, g.group_code, g.version, g.parent_group_id, g.name,
                       g.data_scope, g.is_reusable, g.target_firm_id,
                       g.status, g.is_active, g.maker_id, g.checker_id
                FROM mfe_user_data_group_assignments a
                JOIN mfe_data_groups g ON g.id = a.data_group_id
                WHERE a.target_type = 'FIRM'
                  AND a.external_firm = :firmId
                  AND a.status = 'ACTIVE'
                  AND g.status = 'ACTIVE'
                  AND g.is_active = true
                ORDER BY g.name
                """)
                .param("firmId", externalFirm)
                .query(this::mapGroupRow)
                .list();

        return rows.stream()
                .map(r -> toDto(r, null))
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

    private AdminDtos.DataGroupDto toDto(DbDataGroupRow row, DbDataGroupRow pendingChild) {
        List<AdminDtos.DataGroupItemDto> items = loadResolvedItems(row.id());
        List<String> staticDataTypes = resolveStaticDataTypes(items);
        AdminDtos.PendingDraftSummaryDto pendingSummary = null;
        if (pendingChild != null) {
            List<AdminDtos.DataGroupItemDto> draftItems = loadResolvedItems(pendingChild.id());
            pendingSummary = new AdminDtos.PendingDraftSummaryDto(
                    pendingChild.id(),
                    pendingChild.version(),
                    pendingChild.name(),
                    pendingChild.dataScope(),
                    pendingChild.isScopeLocked(),
                    resolveStaticDataTypes(draftItems),
                    pendingChild.isReusable(),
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
                row.dataScope(),
                row.isScopeLocked(),
                staticDataTypes,
                row.isReusable(),
                row.targetFirmId(),
                row.status(),
                row.isActive(),
                row.makerId(),
                row.checkerId(),
                items,
                pendingSummary != null,
                pendingSummary
        );
    }

    private Optional<DbDataGroupRow> findRowById(String id) {
        return jdbcClient.sql("""
                SELECT id, group_code, version, parent_group_id, name,
                       data_scope, is_reusable, target_firm_id,
                       status, is_active, maker_id, checker_id
                FROM mfe_data_groups
                WHERE id = :id
                """)
                .param("id", id)
                .query(this::mapGroupRow)
                .optional();
    }

    private Optional<DbDataGroupRow> findPendingChildDraft(String parentId) {
        return jdbcClient.sql("""
                SELECT id, group_code, version, parent_group_id, name,
                       data_scope, is_reusable, target_firm_id,
                       status, is_active, maker_id, checker_id
                FROM mfe_data_groups
                WHERE parent_group_id = :parentId
                  AND status = 'PENDING_APPROVAL'
                  AND is_active = true
                """)
                .param("parentId", parentId)
                .query(this::mapGroupRow)
                .optional();
    }

    private int nextVersionForGroupCode(String groupCode) {
        Integer maxVer = jdbcClient.sql("SELECT MAX(version) FROM mfe_data_groups WHERE group_code = :groupCode")
                .param("groupCode", groupCode)
                .query(Integer.class)
                .optional()
                .orElse(1);
        return (maxVer == null ? 1 : maxVer) + 1;
    }

    private String generateUniqueGroupCode() {
        for (int attempt = 0; attempt < 5; attempt++) {
            String candidate = "DG_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
            if (findRowById(candidate).isEmpty()) {
                return candidate;
            }
        }
        return "DG_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
    }

    private void replaceGroupItems(String dataGroupId, List<AdminDtos.DataGroupItemInput> items) {
        jdbcClient.sql("DELETE FROM mfe_data_group_items WHERE data_group_id = :id")
                .param("id", dataGroupId)
                .update();
        insertGroupItems(dataGroupId, items);
    }

    private void insertGroupItems(String dataGroupId, List<AdminDtos.DataGroupItemInput> items) {
        for (AdminDtos.DataGroupItemInput item : items) {
            jdbcClient.sql("""
                    INSERT INTO mfe_data_group_items (id, data_group_id, static_data_type, static_data_id)
                    VALUES (:id, :dataGroupId, :type, :staticDataId)
                    """)
                    .param("id", "DGI-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase(Locale.ROOT))
                    .param("dataGroupId", dataGroupId)
                    .param("type", item.staticDataType())
                    .param("staticDataId", item.staticDataId())
                    .update();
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
            String resolvedFirmId = jdbcClient.sql("""
                    SELECT firm_id
                    FROM firm_settings
                    WHERE LOWER(firm_id) = LOWER(:firmId)
                      AND is_active = true
                    """)
                    .param("firmId", rawTargetFirm)
                    .query(String.class)
                    .optional()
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

    DbDataGroupRow mapGroupRow(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        String rawScope = rs.getString("data_scope");
        return new DbDataGroupRow(
                rs.getString("id"),
                rs.getString("group_code"),
                rs.getInt("version"),
                rs.getString("parent_group_id"),
                rs.getString("name"),
                (rawScope == null || rawScope.isBlank()) ? DataGroupScope.ALL.name() : rawScope,
                rs.getBoolean("is_reusable"),
                rs.getString("target_firm_id"),
                rs.getString("status"),
                rs.getBoolean("is_active"),
                rs.getString("maker_id"),
                rs.getString("checker_id")
        );
    }

    record DbDataGroupRow(
            String id,
            String groupCode,
            int version,
            String parentGroupId,
            String name,
            String dataScope,
            boolean isReusable,
            String targetFirmId,
            String status,
            boolean isActive,
            String makerId,
            String checkerId
    ) {
        boolean isScopeLocked() {
            return !"PENDING_APPROVAL".equals(status) || parentGroupId != null;
        }
    }

    private record ValidatedInput(
            String name,
            DataGroupScope dataScope,
            boolean isReusable,
            String targetFirmId,
            List<AdminDtos.DataGroupItemInput> items
    ) {
    }

    private record RawGroupItemRow(
            String id,
            String staticDataType,
            String staticDataId
    ) {
    }
}
