package com.ias.entitlement.api.mfe;

import com.ias.entitlement.api.repository.DataGroupAssignmentRepository;
import com.ias.entitlement.api.repository.UserAccessStatusRepository;
import com.ias.entitlement.api.repository.UserEntitlementRepository;
import com.ias.entitlement.contract.MfeContext;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Resolves fine-grained MFE policy context (ACTIVE assigned Data Groups,
 * unified {@code user_entitlements}, and fail-closed user disablement) from the database.
 */
@Service
public class MfeContextService {

    private final UserAccessStatusRepository userAccessStatusRepository;
    private final DataGroupAssignmentRepository dataGroupAssignmentRepository;
    private final UserEntitlementRepository userEntitlementRepository;

    public MfeContextService(
            UserAccessStatusRepository userAccessStatusRepository,
            DataGroupAssignmentRepository dataGroupAssignmentRepository,
            UserEntitlementRepository userEntitlementRepository
    ) {
        this.userAccessStatusRepository = userAccessStatusRepository;
        this.dataGroupAssignmentRepository = dataGroupAssignmentRepository;
        this.userEntitlementRepository = userEntitlementRepository;
    }

    public boolean isUserDisabled(String loginId) {
        return loginId != null
                && !loginId.isBlank()
                && userAccessStatusRepository.existsByUserIdAndDisabledTrue(loginId);
    }

    public MfeContext loadForUser(String loginId) {
        if (loginId == null || loginId.isBlank() || isUserDisabled(loginId)) {
            return MfeContext.empty();
        }

        List<String> dataGroupIds = dataGroupAssignmentRepository.findActiveUserAssignedGroupIds(loginId);
        List<UserEntitlementRepository.WorkflowCapabilitySummary> entitlements =
                userEntitlementRepository.findEffectiveCapabilitiesByUserId(loginId);

        Map<String, List<String>> elevatedActions = new LinkedHashMap<>();
        for (UserEntitlementRepository.WorkflowCapabilitySummary row : entitlements) {
            String eemsAction = capabilityCodeToEemsAction(row.capabilityCode());
            if (eemsAction != null) {
                elevatedActions.computeIfAbsent(row.moduleCode(), ignored -> new ArrayList<>()).add(eemsAction);
            }
        }

        return new MfeContext(dataGroupIds, elevatedActions);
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
}
