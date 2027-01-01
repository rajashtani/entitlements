package com.ias.entitlement.api.admin;

import com.ias.entitlement.api.eems.EemsPayloadProvider;
import com.ias.entitlement.api.mfe.MfeContextService;
import com.ias.entitlement.api.security.IasUserPrincipal;
import com.ias.entitlement.contract.EemsPayload;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.sql.Timestamp;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Typeahead search (min 3 chars, max 25 results), firm user directory, and canonical entitlement catalog.
 */
@Service
public class UserFirmDirectoryService {

    public static final int MIN_QUERY_LENGTH = 3;
    public static final int MAX_SEARCH_RESULTS = 25;

    public static final Map<String, List<String>> EEMS_GROUP_DELEGABLE_ACTIONS = Map.of(
            "debt_issuance_ext", List.of("Create", "Modify", "Delete", "Check_L1", "Check_L2", "Export"),
            "external_portal_access", List.of("Export")
    );

    private final JdbcClient jdbcClient;
    private final EemsPayloadProvider eemsPayloadProvider;
    private final RegionEvaluationService regionEvaluationService;
    private final Map<String, AdminDtos.UserDirectoryRecord> directoryByLoginId;

    public UserFirmDirectoryService(
            JdbcClient jdbcClient,
            EemsPayloadProvider eemsPayloadProvider,
            RegionEvaluationService regionEvaluationService,
            ObjectMapper objectMapper
    ) {
        this.jdbcClient = jdbcClient;
        this.eemsPayloadProvider = eemsPayloadProvider;
        this.regionEvaluationService = regionEvaluationService;
        this.directoryByLoginId = loadDirectory(objectMapper);
    }

    public List<AdminDtos.UserSearchResultDto> searchUsers(
            IasUserPrincipal caller,
            String query,
            String userTypeFilter
    ) {
        String trimmed = validateSearchQuery(query);
        String qLower = trimmed.toLowerCase(Locale.ROOT);
        boolean isExtAdmin = "MFE_ADMIN_EXT".equalsIgnoreCase(caller.role());
        String callerFirm = caller.externalFirm();
        Map<String, String> firmNamesById = loadFirmNamesById();

        return directoryByLoginId.values().stream()
                .filter(u -> matchesUserQuery(u, firmNamesById, qLower))
                .filter(u -> !isExtAdmin || (callerFirm != null && callerFirm.equalsIgnoreCase(u.externalFirm())))
                .filter(u -> userTypeFilter == null || userTypeFilter.isBlank()
                        || userTypeFilter.trim().equalsIgnoreCase(u.userType()))
                .limit(MAX_SEARCH_RESULTS)
                .map(u -> enrichUser(u, firmNamesById.get(u.externalFirm())))
                .toList();
    }

    public List<AdminDtos.UserSearchResultDto> listFirmUsers(IasUserPrincipal caller, String firmId) {
        if ("MFE_ADMIN_EXT".equalsIgnoreCase(caller.role())) {
            if (caller.externalFirm() == null || !caller.externalFirm().equalsIgnoreCase(firmId)) {
                throw AdminProblemException.forbidden(
                        "cross-firm-access-denied",
                        "MFE_ADMIN_EXT is strictly scoped to own firm '" + caller.externalFirm() + "'"
                );
            }
        } else if (!isOneOfRoles(caller, "MFE_ADMIN_GIDA", "IT_SUPPORT_RO")) {
            throw AdminProblemException.forbidden(
                    "role-not-authorized",
                    "Role '" + caller.role() + "' cannot list firm users"
            );
        }

        Map<String, String> firmNamesById = loadFirmNamesById();
        return directoryByLoginId.values().stream()
                .filter(u -> u.externalFirm() != null && u.externalFirm().equalsIgnoreCase(firmId))
                .map(u -> enrichUser(u, firmNamesById.get(u.externalFirm())))
                .toList();
    }

    public Optional<AdminDtos.UserDirectoryRecord> findUserRecord(String loginId) {
        if (loginId == null || loginId.isBlank()) {
            return Optional.empty();
        }
        AdminDtos.UserDirectoryRecord found = directoryByLoginId.get(loginId.trim());
        if (found != null) {
            return Optional.of(found);
        }
        // Fallback to EEMS payload provider if not in static directory fixture
        EemsPayload eems = eemsPayloadProvider.fetch("IAS", loginId.trim());
        if (eems.headers().isEmpty()) {
            return Optional.empty();
        }
        String userType = strHeader(eems, "UserType");
        String functionalUnit = strHeader(eems, "FunctionalUnit");
        String externalFirm = strHeader(eems, "ExternalFirm");
        String region = strHeader(eems, "Region");
        String role = strHeader(eems, "Role");
        @SuppressWarnings("unchecked")
        List<String> groups = eems.headers().get("Groups") instanceof List<?> list
                ? list.stream().map(String::valueOf).toList()
                : List.of();
        return Optional.of(new AdminDtos.UserDirectoryRecord(
                loginId.trim(),
                loginId.trim(),
                "User",
                loginId.trim() + "@ias.example.com",
                userType,
                functionalUnit,
                externalFirm,
                region != null ? region : "EMEA",
                role,
                groups
        ));
    }

    public List<AdminDtos.FirmSummaryDto> searchFirms(IasUserPrincipal caller, String query) {
        String trimmed = validateSearchQuery(query);
        String pattern = "%" + trimmed.toLowerCase(Locale.ROOT) + "%";
        boolean isExtAdmin = "MFE_ADMIN_EXT".equalsIgnoreCase(caller.role());

        List<AdminDtos.FirmSummaryDto> matches = jdbcClient.sql("""
                SELECT firm_id, firm_name, region, legal_entity_code, eems_group, maker_checker_enabled, is_active, updated_by, updated_at
                FROM firm_settings
                WHERE is_active = true
                  AND (LOWER(firm_id) LIKE :pattern OR LOWER(firm_name) LIKE :pattern)
                ORDER BY firm_name
                """)
                .param("pattern", pattern)
                .query(this::mapFirmRow)
                .list();

        return matches.stream()
                .filter(f -> !isExtAdmin || f.firmId().equalsIgnoreCase(caller.externalFirm()))
                .limit(MAX_SEARCH_RESULTS)
                .toList();
    }

    public List<AdminDtos.FirmSummaryDto> listFirms(IasUserPrincipal caller) {
        boolean isExtAdmin = "MFE_ADMIN_EXT".equalsIgnoreCase(caller.role());
        List<AdminDtos.FirmSummaryDto> all = jdbcClient.sql("""
                SELECT firm_id, firm_name, region, legal_entity_code, eems_group, maker_checker_enabled, is_active, updated_by, updated_at
                FROM firm_settings
                WHERE is_active = true
                ORDER BY firm_name
                """)
                .query(this::mapFirmRow)
                .list();

        if (isExtAdmin) {
            return all.stream()
                    .filter(f -> f.firmId().equalsIgnoreCase(caller.externalFirm()))
                    .toList();
        }
        return all;
    }

    public AdminDtos.EntitlementCatalogResponse getEntitlementCatalog() {
        List<AdminDtos.EntitlementDefinitionDto> defs = jdbcClient.sql("""
                SELECT ed.entitlement_id,
                       ed.workflow_id,
                       w.code AS workflow_code,
                       w.name AS workflow_name,
                       ed.code,
                       ed.description,
                       ed.is_active
                FROM entitlement_definitions ed
                JOIN workflows w ON w.workflow_id = ed.workflow_id
                WHERE ed.is_active = true
                  AND w.is_active = true
                ORDER BY w.workflow_id, ed.entitlement_id
                """)
                .query((rs, rowNum) -> {
                    String code = rs.getString("code");
                    return new AdminDtos.EntitlementDefinitionDto(
                            rs.getString("entitlement_id"),
                            rs.getString("workflow_id"),
                            rs.getString("workflow_code"),
                            rs.getString("workflow_name"),
                            code,
                            MfeContextService.capabilityCodeToEemsAction(code),
                            rs.getString("description"),
                            rs.getBoolean("is_active")
                    );
                })
                .list();

        return new AdminDtos.EntitlementCatalogResponse(defs, EEMS_GROUP_DELEGABLE_ACTIONS);
    }

    public AdminDtos.UserSearchResultDto enrichUser(AdminDtos.UserDirectoryRecord record) {
        String firmName = record.externalFirm() != null && !record.externalFirm().isBlank()
                ? loadFirmNamesById().get(record.externalFirm())
                : null;
        return enrichUser(record, firmName);
    }

    private AdminDtos.UserSearchResultDto enrichUser(AdminDtos.UserDirectoryRecord record, String firmName) {
        boolean isDisabled = jdbcClient.sql("""
                SELECT is_disabled
                FROM mfe_user_access_status
                WHERE user_id = :userId
                """)
                .param("userId", record.loginId())
                .query(Boolean.class)
                .optional()
                .orElse(false);

        List<String> activeCodes = jdbcClient.sql("""
                SELECT ed.code
                FROM user_entitlements ue
                JOIN entitlement_definitions ed ON ed.entitlement_id = ue.entitlement_id
                WHERE ue.user_id = :userId
                  AND ue.status IN ('ACTIVE', 'PENDING_REVOKE')
                ORDER BY ed.code
                """)
                .param("userId", record.loginId())
                .query(String.class)
                .list();

        List<String> pendingCodes = jdbcClient.sql("""
                SELECT ed.code
                FROM user_entitlements ue
                JOIN entitlement_definitions ed ON ed.entitlement_id = ue.entitlement_id
                WHERE ue.user_id = :userId
                  AND ue.status = 'PENDING_APPROVAL'
                ORDER BY ed.code
                """)
                .param("userId", record.loginId())
                .query(String.class)
                .list();

        List<String> pendingRemovalCodes = jdbcClient.sql("""
                SELECT ed.code
                FROM user_entitlements ue
                JOIN entitlement_definitions ed ON ed.entitlement_id = ue.entitlement_id
                WHERE ue.user_id = :userId
                  AND ue.status = 'PENDING_REVOKE'
                ORDER BY ed.code
                """)
                .param("userId", record.loginId())
                .query(String.class)
                .list();

        return new AdminDtos.UserSearchResultDto(
                record.loginId(),
                record.firstName(),
                record.lastName(),
                record.email(),
                record.userType(),
                record.functionalUnit(),
                record.externalFirm(),
                firmName,
                record.region(),
                record.role(),
                record.eemsGroups(),
                isDisabled,
                activeCodes,
                pendingCodes,
                pendingRemovalCodes
        );
    }

    private Map<String, String> loadFirmNamesById() {
        Map<String, String> map = new LinkedHashMap<>();
        jdbcClient.sql("SELECT firm_id, firm_name FROM firm_settings")
                .query((rs, rowNum) -> Map.entry(rs.getString("firm_id"), rs.getString("firm_name")))
                .list()
                .forEach(e -> map.put(e.getKey(), e.getValue()));
        return map;
    }

    private static boolean matchesUserQuery(
            AdminDtos.UserDirectoryRecord u,
            Map<String, String> firmNamesById,
            String qLower
    ) {
        if (containsIgnoreCase(u.loginId(), qLower)) return true;
        if (containsIgnoreCase(u.firstName(), qLower)) return true;
        if (containsIgnoreCase(u.lastName(), qLower)) return true;
        String fullName = ((u.firstName() != null ? u.firstName() : "") + " "
                + (u.lastName() != null ? u.lastName() : "")).trim();
        if (containsIgnoreCase(fullName, qLower)) return true;
        if (containsIgnoreCase(u.email(), qLower)) return true;
        if (containsIgnoreCase(u.externalFirm(), qLower)) return true;
        if (u.externalFirm() != null && containsIgnoreCase(firmNamesById.get(u.externalFirm()), qLower)) {
            return true;
        }
        return false;
    }

    private static boolean containsIgnoreCase(String value, String needleLower) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(needleLower);
    }

    private AdminDtos.FirmSummaryDto mapFirmRow(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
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
    }

    private static String validateSearchQuery(String query) {
        if (query == null || query.trim().length() < MIN_QUERY_LENGTH) {
            throw AdminProblemException.badRequest(
                    "search-query-too-short",
                    "Typeahead search parameter 'q' must be at least " + MIN_QUERY_LENGTH + " characters"
            );
        }
        return query.trim();
    }

    private static boolean isOneOfRoles(IasUserPrincipal caller, String... roles) {
        String callerRole = caller.role();
        if (callerRole == null) {
            return false;
        }
        for (String r : roles) {
            if (r.equalsIgnoreCase(callerRole)) {
                return true;
            }
        }
        return false;
    }

    private static String strHeader(EemsPayload eems, String key) {
        Object val = eems.headers().get(key);
        return val == null ? null : val.toString();
    }

    private static Map<String, AdminDtos.UserDirectoryRecord> loadDirectory(ObjectMapper objectMapper) {
        ClassPathResource resource = new ClassPathResource("static-data-mocks/users-directory.json");
        if (!resource.exists()) {
            return Map.of();
        }
        try (InputStream is = resource.getInputStream()) {
            List<AdminDtos.UserDirectoryRecord> list = objectMapper.readValue(is, new TypeReference<>() {});
            Map<String, AdminDtos.UserDirectoryRecord> map = new LinkedHashMap<>();
            for (AdminDtos.UserDirectoryRecord rec : list) {
                map.put(rec.loginId(), rec);
            }
            return Map.copyOf(map);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to load users-directory.json", ex);
        }
    }
}
