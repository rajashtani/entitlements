package com.ias.entitlement.api.mfe;

import com.ias.entitlement.contract.MfeContext;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Resolves fine-grained MFE policy context (ACTIVE Data Groups, Direct Issuance flags,
 * Placing Dealer restrictions, unified {@code user_entitlements}, and fail-closed user disablement)
 * from the database.
 */
@Service
public class MfeContextService {

    private final JdbcClient jdbcClient;

    public MfeContextService(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public boolean isUserDisabled(String loginId) {
        if (loginId == null || loginId.isBlank()) {
            return false;
        }
        return jdbcClient.sql("""
                SELECT is_disabled
                FROM mfe_user_access_status
                WHERE user_id = :userId
                """)
                .param("userId", loginId)
                .query(Boolean.class)
                .optional()
                .orElse(false);
    }

    public MfeContext loadForUser(String loginId) {
        if (loginId == null || loginId.isBlank()) {
            return MfeContext.empty();
        }
        if (isUserDisabled(loginId)) {
            return MfeContext.empty();
        }

        List<DataGroupRow> activeGroups = jdbcClient.sql("""
                SELECT g.id, g.allows_direct_issuance, g.placing_dealer_restricted
                FROM mfe_user_data_group_assignments a
                JOIN mfe_data_groups g ON g.id = a.data_group_id
                WHERE a.target_type = 'USER'
                  AND a.user_id = :userId
                  AND a.status = 'ACTIVE'
                  AND g.status = 'ACTIVE'
                  AND g.is_active = true
                ORDER BY g.id
                """)
                .param("userId", loginId)
                .query((rs, rowNum) -> new DataGroupRow(
                        rs.getString("id"),
                        rs.getBoolean("allows_direct_issuance"),
                        rs.getBoolean("placing_dealer_restricted")
                ))
                .list();

        List<String> dataGroupIds = activeGroups.stream().map(DataGroupRow::id).distinct().toList();
        boolean allowsDirectIssuance = activeGroups.stream().anyMatch(DataGroupRow::allowsDirectIssuance);
        boolean placingDealerRestricted = activeGroups.stream().anyMatch(DataGroupRow::placingDealerRestricted);

        List<EntitlementRow> entitlements = jdbcClient.sql("""
                SELECT w.code AS module_code, ed.code AS capability_code
                FROM user_entitlements ue
                JOIN entitlement_definitions ed ON ed.entitlement_id = ue.entitlement_id
                JOIN workflows w ON w.workflow_id = ed.workflow_id
                WHERE ue.user_id = :userId
                  AND ue.status IN ('ACTIVE', 'PENDING_REVOKE')
                  AND ed.is_active = true
                  AND w.is_active = true
                ORDER BY w.code, ed.code
                """)
                .param("userId", loginId)
                .query((rs, rowNum) -> new EntitlementRow(
                        rs.getString("module_code"),
                        rs.getString("capability_code")
                ))
                .list();

        Map<String, List<String>> elevatedActions = new LinkedHashMap<>();
        for (EntitlementRow row : entitlements) {
            String eemsAction = capabilityCodeToEemsAction(row.capabilityCode());
            if (eemsAction != null) {
                elevatedActions.computeIfAbsent(row.moduleCode(), ignored -> new ArrayList<>()).add(eemsAction);
            }
        }

        return new MfeContext(dataGroupIds, allowsDirectIssuance, placingDealerRestricted, elevatedActions);
    }

    public static String capabilityCodeToEemsAction(String capabilityCode) {
        if (capabilityCode == null || !capabilityCode.startsWith("ui:action:")) {
            return null;
        }
        int lastColon = capabilityCode.lastIndexOf(':');
        if (lastColon < 0 || lastColon == capabilityCode.length() - 1) {
            return null;
        }
        String slug = capabilityCode.substring(lastColon + 1).toLowerCase(Locale.ROOT);
        return switch (slug) {
            case "view" -> "View";
            case "create" -> "Create";
            case "modify" -> "Modify";
            case "delete" -> "Delete";
            case "check_l1" -> "Check_L1";
            case "check_l2" -> "Check_L2";
            case "attest" -> "Attest";
            case "export" -> "Export";
            case "admin" -> "Admin";
            default -> null;
        };
    }

    private record DataGroupRow(String id, boolean allowsDirectIssuance, boolean placingDealerRestricted) {
    }

    private record EntitlementRow(String moduleCode, String capabilityCode) {
    }
}
