package com.ias.entitlement.api.admin;

import com.ias.entitlement.api.eems.EemsPayloadProvider;
import com.ias.entitlement.api.entity.FirmSettingsEntity;
import com.ias.entitlement.api.entity.UserAccessStatusEntity;
import com.ias.entitlement.api.mfe.MfeContextService;
import com.ias.entitlement.api.repository.EntitlementDefinitionRepository;
import com.ias.entitlement.api.repository.FirmSettingsRepository;
import com.ias.entitlement.api.repository.UserAccessStatusRepository;
import com.ias.entitlement.api.repository.UserEntitlementRepository;
import com.ias.entitlement.api.security.IasUserPrincipal;
import com.ias.entitlement.contract.EemsPayload;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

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

    private final FirmSettingsRepository firmSettingsRepository;
    private final EntitlementDefinitionRepository entitlementDefinitionRepository;
    private final UserAccessStatusRepository userAccessStatusRepository;
    private final UserEntitlementRepository userEntitlementRepository;
    private final EemsPayloadProvider eemsPayloadProvider;
    private final RegionEvaluationService regionEvaluationService;
    private final Map<String, AdminDtos.UserDirectoryRecord> directoryByLoginId;

    public UserFirmDirectoryService(
            FirmSettingsRepository firmSettingsRepository,
            EntitlementDefinitionRepository entitlementDefinitionRepository,
            UserAccessStatusRepository userAccessStatusRepository,
            UserEntitlementRepository userEntitlementRepository,
            EemsPayloadProvider eemsPayloadProvider,
            RegionEvaluationService regionEvaluationService,
            ObjectMapper objectMapper
    ) {
        this.firmSettingsRepository = firmSettingsRepository;
        this.entitlementDefinitionRepository = entitlementDefinitionRepository;
        this.userAccessStatusRepository = userAccessStatusRepository;
        this.userEntitlementRepository = userEntitlementRepository;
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

        List<AdminDtos.UserDirectoryRecord> matched = directoryByLoginId.values().stream()
                .filter(u -> matchesUserQuery(u, firmNamesById, qLower))
                .filter(u -> !isExtAdmin || (callerFirm != null && callerFirm.equalsIgnoreCase(u.externalFirm())))
                .filter(u -> userTypeFilter == null || userTypeFilter.isBlank()
                        || userTypeFilter.trim().equalsIgnoreCase(u.userType()))
                .limit(MAX_SEARCH_RESULTS)
                .toList();

        return enrichUsers(matched, firmNamesById);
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
        List<AdminDtos.UserDirectoryRecord> firmUsers = directoryByLoginId.values().stream()
                .filter(u -> u.externalFirm() != null && u.externalFirm().equalsIgnoreCase(firmId))
                .toList();

        return enrichUsers(firmUsers, firmNamesById);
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
        boolean isExtAdmin = "MFE_ADMIN_EXT".equalsIgnoreCase(caller.role());

        return firmSettingsRepository.searchActiveFirms(trimmed).stream()
                .map(regionEvaluationService::toFirmSummaryDto)
                .filter(f -> !isExtAdmin || f.firmId().equalsIgnoreCase(caller.externalFirm()))
                .limit(MAX_SEARCH_RESULTS)
                .toList();
    }

    public List<AdminDtos.FirmSummaryDto> listFirms(IasUserPrincipal caller) {
        boolean isExtAdmin = "MFE_ADMIN_EXT".equalsIgnoreCase(caller.role());
        List<AdminDtos.FirmSummaryDto> all = firmSettingsRepository.findByActiveTrueOrderByFirmNameAsc().stream()
                .map(regionEvaluationService::toFirmSummaryDto)
                .toList();

        if (isExtAdmin) {
            return all.stream()
                    .filter(f -> f.firmId().equalsIgnoreCase(caller.externalFirm()))
                    .toList();
        }
        return all;
    }

    public AdminDtos.EntitlementCatalogResponse getEntitlementCatalog() {
        List<AdminDtos.EntitlementDefinitionDto> defs = entitlementDefinitionRepository
                .findAllActiveWithActiveWorkflow()
                .stream()
                .map(ed -> new AdminDtos.EntitlementDefinitionDto(
                        ed.getEntitlementId(),
                        ed.getWorkflowId(),
                        ed.getWorkflow().getCode(),
                        ed.getWorkflow().getName(),
                        ed.getCode(),
                        MfeContextService.capabilityCodeToEemsAction(ed.getCode()),
                        ed.getDescription(),
                        ed.isActive()
                ))
                .toList();

        return new AdminDtos.EntitlementCatalogResponse(defs, EEMS_GROUP_DELEGABLE_ACTIONS);
    }

    public AdminDtos.UserSearchResultDto enrichUser(AdminDtos.UserDirectoryRecord record) {
        Map<String, String> firmNamesById = (record.externalFirm() != null && !record.externalFirm().isBlank())
                ? loadFirmNamesById()
                : Map.of();
        return enrichUsers(List.of(record), firmNamesById).getFirst();
    }

    private List<AdminDtos.UserSearchResultDto> enrichUsers(
            List<AdminDtos.UserDirectoryRecord> records,
            Map<String, String> firmNamesById
    ) {
        if (records.isEmpty()) {
            return List.of();
        }
        List<String> userIds = records.stream().map(AdminDtos.UserDirectoryRecord::loginId).toList();

        Set<String> disabledUsers = userAccessStatusRepository.findByUserIdInAndDisabledTrue(userIds).stream()
                .map(UserAccessStatusEntity::getUserId)
                .collect(Collectors.toSet());

        Map<String, List<String>> activeByUser = new LinkedHashMap<>();
        Map<String, List<String>> pendingByUser = new LinkedHashMap<>();
        Map<String, List<String>> pendingRemovalByUser = new LinkedHashMap<>();

        for (UserEntitlementRepository.UserEntitlementSummary ue : userEntitlementRepository.findSummariesByUserIdIn(userIds)) {
            String code = ue.code();
            String status = ue.status();
            if ("ACTIVE".equals(status)) {
                activeByUser.computeIfAbsent(ue.userId(), ignored -> new ArrayList<>()).add(code);
            } else if ("PENDING_REVOKE".equals(status)) {
                activeByUser.computeIfAbsent(ue.userId(), ignored -> new ArrayList<>()).add(code);
                pendingRemovalByUser.computeIfAbsent(ue.userId(), ignored -> new ArrayList<>()).add(code);
            } else if ("PENDING_APPROVAL".equals(status)) {
                pendingByUser.computeIfAbsent(ue.userId(), ignored -> new ArrayList<>()).add(code);
            }
        }

        List<AdminDtos.UserSearchResultDto> results = new ArrayList<>(records.size());
        for (AdminDtos.UserDirectoryRecord record : records) {
            String firmName = record.externalFirm() != null ? firmNamesById.get(record.externalFirm()) : null;
            results.add(new AdminDtos.UserSearchResultDto(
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
                    disabledUsers.contains(record.loginId()),
                    activeByUser.getOrDefault(record.loginId(), List.of()),
                    pendingByUser.getOrDefault(record.loginId(), List.of()),
                    pendingRemovalByUser.getOrDefault(record.loginId(), List.of())
            ));
        }
        return results;
    }

    private Map<String, String> loadFirmNamesById() {
        Map<String, String> map = new LinkedHashMap<>();
        for (FirmSettingsEntity firm : firmSettingsRepository.findAll()) {
            map.put(firm.getFirmId(), firm.getFirmName());
        }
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
