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
 * Data Group lifecycle administration ({@code MFE_ADMIN_BIZ} authoring, versioned draft edits {@code vN -> vN+1},
 * {@code PENDING_APPROVAL}-only deletion, deactivation, and role-scoped listing).
 */
@Service
public class DataGroupAdminService {

    private static final Set<String> SUPPORTED_REGIONS = Set.of("EMEA", "NAM");
    private static final Set<String> EMEA_ITEM_TYPES = Set.of("ISSUING_AGENCY", "DEALER");
    private static final Set<String> NAM_ITEM_TYPES = Set.of("PRODUCT");
    public static final int MIN_SEARCH_QUERY_LENGTH = 3;
    public static final int MAX_SEARCH_RESULTS = 50;

    private final JdbcClient jdbcClient;
    private final StaticDataProvider staticDataProvider;
    private final AuditLogService auditLogService;

    public DataGroupAdminService(
            JdbcClient jdbcClient,
            StaticDataProvider staticDataProvider,
            AuditLogService auditLogService
    ) {
        this.jdbcClient = jdbcClient;
        this.staticDataProvider = staticDataProvider;
        this.auditLogService = auditLogService;
    }

    public List<AdminDtos.DataGroupDto> listDataGroups(IasUserPrincipal caller, String regionFilter) {
        return listDataGroups(caller, regionFilter, null, null);
    }

    public List<AdminDtos.DataGroupDto> listDataGroups(
            IasUserPrincipal caller,
            String regionFilter,
            String staticDataTypeFilter
    ) {
        return listDataGroups(caller, regionFilter, staticDataTypeFilter, null);
    }

    public List<AdminDtos.DataGroupDto> listDataGroups(
            IasUserPrincipal caller,
            String regionFilter,
            String staticDataTypeFilter,
            String query
    ) {
        String callerRole = caller.role() == null ? "" : caller.role().toUpperCase(Locale.ROOT);
        String normalizedRegion = (regionFilter == null || regionFilter.isBlank())
                ? null
                : regionFilter.trim().toUpperCase(Locale.ROOT);
        String normalizedStaticDataType = (staticDataTypeFilter == null || staticDataTypeFilter.isBlank())
                ? null
                : LocalJsonStaticDataProvider.normalizeAndValidateType(staticDataTypeFilter);
        String normalizedQueryLower = validateOptionalSearchQuery(query);

        if ("MFE_ADMIN_EXT".equals(callerRole)) {
            List<AdminDtos.DataGroupDto> firmGroups =
                    listFirmAssignedDataGroups(caller.externalFirm(), normalizedRegion, normalizedStaticDataType);
            if (normalizedQueryLower == null) {
                return firmGroups;
            }
            return firmGroups.stream()
                    .filter(dto -> matchesDataGroupQuery(dto, normalizedQueryLower))
                    .limit(MAX_SEARCH_RESULTS)
                    .toList();
        }

        List<DbDataGroupRow> rows = jdbcClient.sql("""
                SELECT id, group_code, version, parent_group_id, name, region, group_type,
                       is_reusable, target_firm_id, allows_direct_issuance, placing_dealer_restricted,
                       status, is_active, maker_id, checker_id
                FROM mfe_data_groups
                WHERE is_active = true
                  AND status IN ('ACTIVE', 'PENDING_APPROVAL')
                ORDER BY region, group_code, version
                """)
                .query(this::mapGroupRow)
                .list();

        Map<String, DbDataGroupRow> pendingChildByParentId = new LinkedHashMap<>();
        List<DbDataGroupRow> primaryRows = new ArrayList<>();

        for (DbDataGroupRow row : rows) {
            if (normalizedRegion != null && !normalizedRegion.equalsIgnoreCase(row.region())) {
                continue;
            }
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
                        || normalizedStaticDataType.equalsIgnoreCase(dto.staticDataType()));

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
        ValidatedInput input = validateUpsertInput(request, null);

        String baseCode = (request.groupCode() != null && !request.groupCode().isBlank())
                ? sanitizeCode(request.groupCode())
                : "DG_" + input.region() + "_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);

        if (findRowById(baseCode).isPresent()) {
            throw AdminProblemException.conflict(
                    "duplicate-data-group-code",
                    "Data Group with code/id '" + baseCode + "' already exists"
            );
        }

        jdbcClient.sql("""
                INSERT INTO mfe_data_groups
                    (id, group_code, version, parent_group_id, name, region, group_type,
                     is_reusable, target_firm_id, allows_direct_issuance, placing_dealer_restricted,
                     status, is_active, maker_id, checker_id)
                VALUES
                    (:id, :groupCode, 1, NULL, :name, :region, :groupType,
                     :isReusable, :targetFirmId, :allowsDirectIssuance, :placingDealerRestricted,
                     'PENDING_APPROVAL', true, :makerId, NULL)
                """)
                .param("id", baseCode)
                .param("groupCode", baseCode)
                .param("name", input.name())
                .param("region", input.region())
                .param("groupType", input.groupType())
                .param("isReusable", input.isReusable())
                .param("targetFirmId", input.targetFirmId())
                .param("allowsDirectIssuance", input.allowsDirectIssuance())
                .param("placingDealerRestricted", input.placingDealerRestricted())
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
                        "region", input.region(),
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

        ValidatedInput input = validateUpsertInput(request, existing.region());

        if ("PENDING_APPROVAL".equals(existing.status())) {
            // Direct update to an unapproved draft (v1 or vN+1)
            jdbcClient.sql("""
                    UPDATE mfe_data_groups
                    SET name = :name,
                        group_type = :groupType,
                        is_reusable = :isReusable,
                        target_firm_id = :targetFirmId,
                        allows_direct_issuance = :allowsDirectIssuance,
                        placing_dealer_restricted = :placingDealerRestricted,
                        maker_id = :makerId
                    WHERE id = :id
                    """)
                    .param("name", input.name())
                    .param("groupType", input.groupType())
                    .param("isReusable", input.isReusable())
                    .param("targetFirmId", input.targetFirmId())
                    .param("allowsDirectIssuance", input.allowsDirectIssuance())
                    .param("placingDealerRestricted", input.placingDealerRestricted())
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
                        group_type = :groupType,
                        is_reusable = :isReusable,
                        target_firm_id = :targetFirmId,
                        allows_direct_issuance = :allowsDirectIssuance,
                        placing_dealer_restricted = :placingDealerRestricted,
                        maker_id = :makerId
                    WHERE id = :id
                    """)
                    .param("name", input.name())
                    .param("groupType", input.groupType())
                    .param("isReusable", input.isReusable())
                    .param("targetFirmId", input.targetFirmId())
                    .param("allowsDirectIssuance", input.allowsDirectIssuance())
                    .param("placingDealerRestricted", input.placingDealerRestricted())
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
                        (id, group_code, version, parent_group_id, name, region, group_type,
                         is_reusable, target_firm_id, allows_direct_issuance, placing_dealer_restricted,
                         status, is_active, maker_id, checker_id)
                    VALUES
                        (:id, :groupCode, :version, :parentGroupId, :name, :region, :groupType,
                         :isReusable, :targetFirmId, :allowsDirectIssuance, :placingDealerRestricted,
                         'PENDING_APPROVAL', true, :makerId, NULL)
                    """)
                    .param("id", draftId)
                    .param("groupCode", existing.groupCode())
                    .param("version", draftVersion)
                    .param("parentGroupId", existing.id())
                    .param("name", input.name())
                    .param("region", existing.region())
                    .param("groupType", input.groupType())
                    .param("isReusable", input.isReusable())
                    .param("targetFirmId", input.targetFirmId())
                    .param("allowsDirectIssuance", input.allowsDirectIssuance())
                    .param("placingDealerRestricted", input.placingDealerRestricted())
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
        Map<String, AdminDtos.StaticDataItemDto> catalog = staticDataProvider.indexAllById();
        return jdbcClient.sql("""
                SELECT id, static_data_type, static_data_id
                FROM mfe_data_group_items
                WHERE data_group_id = :dataGroupId
                ORDER BY static_data_type, static_data_id
                """)
                .param("dataGroupId", dataGroupId)
                .query((rs, rowNum) -> {
                    String itemId = rs.getString("id");
                    String type = rs.getString("static_data_type");
                    String staticId = rs.getString("static_data_id");
                    AdminDtos.StaticDataItemDto meta = catalog.get(staticId);
                    return new AdminDtos.DataGroupItemDto(
                            itemId,
                            type,
                            staticId,
                            meta != null ? meta.code() : staticId,
                            meta != null ? meta.name() : staticId,
                            meta != null ? meta.region() : null
                    );
                })
                .list();
    }

    public static String resolveStaticDataType(
            List<AdminDtos.DataGroupItemDto> items,
            String region,
            String groupType
    ) {
        if (items != null && !items.isEmpty()) {
            return items.getFirst().staticDataType();
        }
        if ("NAM".equalsIgnoreCase(region) || "PRODUCT_BUNDLE".equalsIgnoreCase(groupType)) {
            return "PRODUCT";
        }
        if ("DEALER".equalsIgnoreCase(groupType)) {
            return "DEALER";
        }
        return "ISSUING_AGENCY";
    }

    private List<AdminDtos.DataGroupDto> listFirmAssignedDataGroups(
            String externalFirm,
            String regionFilter,
            String staticDataTypeFilter
    ) {
        if (externalFirm == null || externalFirm.isBlank()) {
            return List.of();
        }
        List<DbDataGroupRow> rows = jdbcClient.sql("""
                SELECT DISTINCT g.id, g.group_code, g.version, g.parent_group_id, g.name, g.region, g.group_type,
                       g.is_reusable, g.target_firm_id, g.allows_direct_issuance, g.placing_dealer_restricted,
                       g.status, g.is_active, g.maker_id, g.checker_id
                FROM mfe_user_data_group_assignments a
                JOIN mfe_data_groups g ON g.id = a.data_group_id
                WHERE a.target_type = 'FIRM'
                  AND a.external_firm = :firmId
                  AND a.status = 'ACTIVE'
                  AND g.status = 'ACTIVE'
                  AND g.is_active = true
                ORDER BY g.region, g.name
                """)
                .param("firmId", externalFirm)
                .query(this::mapGroupRow)
                .list();

        return rows.stream()
                .filter(r -> regionFilter == null || regionFilter.equalsIgnoreCase(r.region()))
                .map(r -> toDto(r, null))
                .filter(dto -> staticDataTypeFilter == null
                        || staticDataTypeFilter.equalsIgnoreCase(dto.staticDataType()))
                .toList();
    }

    private AdminDtos.DataGroupDto toDto(DbDataGroupRow row, DbDataGroupRow pendingChild) {
        List<AdminDtos.DataGroupItemDto> items = loadResolvedItems(row.id());
        String staticDataType = resolveStaticDataType(items, row.region(), row.groupType());
        AdminDtos.PendingDraftSummaryDto pendingSummary = null;
        if (pendingChild != null) {
            List<AdminDtos.DataGroupItemDto> draftItems = loadResolvedItems(pendingChild.id());
            pendingSummary = new AdminDtos.PendingDraftSummaryDto(
                    pendingChild.id(),
                    pendingChild.version(),
                    pendingChild.name(),
                    pendingChild.groupType(),
                    resolveStaticDataType(draftItems, pendingChild.region(), pendingChild.groupType()),
                    pendingChild.isReusable(),
                    pendingChild.targetFirmId(),
                    pendingChild.allowsDirectIssuance(),
                    pendingChild.placingDealerRestricted(),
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
                row.region(),
                row.groupType(),
                staticDataType,
                row.isReusable(),
                row.targetFirmId(),
                row.allowsDirectIssuance(),
                row.placingDealerRestricted(),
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
                SELECT id, group_code, version, parent_group_id, name, region, group_type,
                       is_reusable, target_firm_id, allows_direct_issuance, placing_dealer_restricted,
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
                SELECT id, group_code, version, parent_group_id, name, region, group_type,
                       is_reusable, target_firm_id, allows_direct_issuance, placing_dealer_restricted,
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

    private ValidatedInput validateUpsertInput(AdminDtos.DataGroupUpsertRequest req, String lockedRegion) {
        if (req == null || req.name() == null || req.name().isBlank()) {
            throw AdminProblemException.badRequest("missing-data-group-name", "Data Group name is required");
        }
        String region = lockedRegion != null
                ? lockedRegion
                : (req.region() == null ? "" : req.region().trim().toUpperCase(Locale.ROOT));
        if (!SUPPORTED_REGIONS.contains(region)) {
            throw AdminProblemException.badRequest(
                    "invalid-data-group-region",
                    "Data Group region must be EMEA or NAM"
            );
        }
        if (req.items() == null || req.items().isEmpty()) {
            throw AdminProblemException.badRequest(
                    "empty-data-group-items",
                    "Data Group must include at least one Static Data item"
            );
        }

        Set<String> allowedTypes = "EMEA".equals(region) ? EMEA_ITEM_TYPES : NAM_ITEM_TYPES;
        Set<String> seenKeys = new LinkedHashSet<>();
        List<AdminDtos.DataGroupItemInput> normalizedItems = new ArrayList<>();
        String groupStaticDataType = null;

        for (AdminDtos.DataGroupItemInput raw : req.items()) {
            String type = LocalJsonStaticDataProvider.normalizeAndValidateType(raw.staticDataType());
            if (!allowedTypes.contains(type)) {
                throw AdminProblemException.badRequest(
                        "invalid-regional-static-data-type",
                        "Region " + region + " Data Groups allow only " + allowedTypes + " (received " + type + ")"
                );
            }
            if (groupStaticDataType == null) {
                groupStaticDataType = type;
            } else if (!groupStaticDataType.equals(type)) {
                throw AdminProblemException.badRequest(
                        "mixed-static-data-types-not-allowed",
                        "A Data Group must contain items of a single staticDataType (cannot mix "
                                + groupStaticDataType + " and " + type + ")"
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

        boolean isReusable = req.isReusable() == null || req.isReusable();
        String targetFirmId = (!isReusable && req.targetFirmId() != null && !req.targetFirmId().isBlank())
                ? req.targetFirmId().trim()
                : null;
        String groupType = (req.groupType() == null || req.groupType().isBlank())
                ? switch (groupStaticDataType != null ? groupStaticDataType : "") {
                    case "PRODUCT" -> "PRODUCT_BUNDLE";
                    case "DEALER" -> "DEALER";
                    default -> "ISSUER";
                }
                : req.groupType().trim().toUpperCase(Locale.ROOT);

        return new ValidatedInput(
                req.name().trim(),
                region,
                groupType,
                isReusable,
                targetFirmId,
                Boolean.TRUE.equals(req.allowsDirectIssuance()),
                Boolean.TRUE.equals(req.placingDealerRestricted()),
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
        if (containsIgnoreCase(dto.region(), qLower)) return true;
        if (containsIgnoreCase(dto.groupType(), qLower)) return true;
        if (containsIgnoreCase(dto.staticDataType(), qLower)) return true;
        if (containsIgnoreCase(dto.targetFirmId(), qLower)) return true;
        if (containsIgnoreCase(dto.makerId(), qLower)) return true;
        if (containsIgnoreCase(dto.checkerId(), qLower)) return true;
        if (matchesItemsQuery(dto.items(), qLower)) return true;

        AdminDtos.PendingDraftSummaryDto draft = dto.pendingDraft();
        if (draft != null) {
            if (containsIgnoreCase(draft.draftId(), qLower)) return true;
            if (containsIgnoreCase(draft.name(), qLower)) return true;
            if (containsIgnoreCase(draft.groupType(), qLower)) return true;
            if (containsIgnoreCase(draft.staticDataType(), qLower)) return true;
            if (containsIgnoreCase(draft.targetFirmId(), qLower)) return true;
            if (containsIgnoreCase(draft.makerId(), qLower)) return true;
            if (matchesItemsQuery(draft.items(), qLower)) return true;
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

    private static String sanitizeCode(String raw) {
        return raw.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9_\\-]", "_");
    }

    DbDataGroupRow mapGroupRow(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new DbDataGroupRow(
                rs.getString("id"),
                rs.getString("group_code"),
                rs.getInt("version"),
                rs.getString("parent_group_id"),
                rs.getString("name"),
                rs.getString("region"),
                rs.getString("group_type"),
                rs.getBoolean("is_reusable"),
                rs.getString("target_firm_id"),
                rs.getBoolean("allows_direct_issuance"),
                rs.getBoolean("placing_dealer_restricted"),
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
            String region,
            String groupType,
            boolean isReusable,
            String targetFirmId,
            boolean allowsDirectIssuance,
            boolean placingDealerRestricted,
            String status,
            boolean isActive,
            String makerId,
            String checkerId
    ) {
    }

    private record ValidatedInput(
            String name,
            String region,
            String groupType,
            boolean isReusable,
            String targetFirmId,
            boolean allowsDirectIssuance,
            boolean placingDealerRestricted,
            List<AdminDtos.DataGroupItemInput> items
    ) {
    }
}
