package com.ias.entitlement.mappings;

import com.ias.entitlement.contract.CapabilityRequest;
import com.ias.entitlement.contract.Decision;
import com.ias.entitlement.contract.EemsPayload;
import com.ias.entitlement.contract.EntitlementEvaluator;
import com.ias.entitlement.contract.MfeContext;
import com.ias.entitlement.contract.UserProfile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IasPhase1MappingsTest {

    private EntitlementEvaluator evaluator;

    @BeforeEach
    void setUp() {
        evaluator = new CompiledEntitlementEvaluator();
    }

    @Test
    @DisplayName("ServiceLoader discovers CompiledEntitlementEvaluator and exposes mappingVersion")
    void serviceLoaderDiscoversEvaluator() {
        List<EntitlementEvaluator> evaluators = ServiceLoader.load(EntitlementEvaluator.class)
                .stream()
                .map(ServiceLoader.Provider::get)
                .toList();

        assertEquals(1, evaluators.size());
        assertEquals(IasPhase1Mappings.MAPPING_VERSION, evaluators.getFirst().mappingVersion());
        assertFalse(evaluators.getFirst().registeredCapabilities().isEmpty());
    }

    @Test
    @DisplayName("Phase 1 feature flags hide Corporate_Actions and Reconciliation even when present in EEMS")
    void phase1FeatureFlagsDenyCorporateActionsAndReconciliation() {
        UserProfile profile = new UserProfile("ops_superuser", "EMEA", "IAS", null);
        EemsPayload eems = new EemsPayload(
                Map.of(
                        "UserType", "Internal",
                        "FunctionalUnit", "OPERATIONS",
                        "Groups", List.of("debt_issuance_ops", "corporate_actions_ops", "recon_substantiation_ops")
                ),
                Map.of(
                        "Corporate_Actions", List.of("View", "Create"),
                        "Reconciliation", List.of("View", "Create")
                )
        );

        Decision corpMenu = evaluator.evaluate(new CapabilityRequest(IasCapabilities.MENU_CORPORATE_ACTIONS, profile, eems, MfeContext.empty()));
        Decision corpAction = evaluator.evaluate(new CapabilityRequest("ui:action:corporate-actions:view", profile, eems, MfeContext.empty()));
        Decision reconMenu = evaluator.evaluate(new CapabilityRequest(IasCapabilities.MENU_RECONCILIATION, profile, eems, MfeContext.empty()));
        Decision reconAction = evaluator.evaluate(new CapabilityRequest("ui:action:reconciliation:view", profile, eems, MfeContext.empty()));

        assertFalse(corpMenu.allowed());
        assertFalse(corpAction.allowed());
        assertFalse(reconMenu.allowed());
        assertFalse(reconAction.allowed());
        assertTrue(corpMenu.reason().contains("Phase 1"));
        assertTrue(reconMenu.reason().contains("Phase 1"));
    }

    @Test
    @DisplayName("External ISSUER baseline gets View only, no Direct Issuance, and no Manual Trade")
    void externalIssuerBaseline() {
        UserProfile profile = new UserProfile("issuer_emea_baseline", "EMEA", "IAS", null);
        EemsPayload eems = new EemsPayload(
                Map.of(
                        "UserType", "External",
                        "ExternalFirm", "Global_Issuer_PLC",
                        "Role", "ISSUER",
                        "Groups", List.of("debt_issuance_ext")
                ),
                Map.of(
                        "Dashboards", List.of("View"),
                        "Issuance_Mgmt", List.of("View"),
                        "Trade_Settlement_Mgmt", List.of("View"),
                        "Payments", List.of("View"),
                        "Ledger", List.of("View"),
                        "Reports", List.of("View")
                )
        );

        assertTrue(eval(IasCapabilities.MENU_DASHBOARD, profile, eems, MfeContext.empty()).allowed());
        assertTrue(eval(IasCapabilities.MENU_ISSUANCE_PROGRAMS, profile, eems, MfeContext.empty()).allowed());
        assertTrue(eval(IasCapabilities.MENU_LEDGER, profile, eems, MfeContext.empty()).allowed());
        assertTrue(eval("ui:action:issuance:view", profile, eems, MfeContext.empty()).allowed());

        // Denied without MFE elevation / Data Group
        assertFalse(eval(IasCapabilities.MENU_ISSUANCE_DIRECT, profile, eems, MfeContext.empty()).allowed());
        assertFalse(eval("ui:action:issuance:create", profile, eems, MfeContext.empty()).allowed());
        assertFalse(eval("ui:action:trade-settlement:check_l1", profile, eems, MfeContext.empty()).allowed());
        assertFalse(eval(IasCapabilities.FEATURE_MANUAL_TRADE, profile, eems, MfeContext.empty()).allowed());
        assertFalse(eval(IasCapabilities.MENU_ADMIN, profile, eems, MfeContext.empty()).allowed());
    }

    @Test
    @DisplayName("External ISSUER elevated via MFE gets Direct Issuance and elevated Create/Check_L1 within Group ceiling")
    void externalIssuerElevated() {
        UserProfile profile = new UserProfile("issuer_emea_elevated", "EMEA", "IAS", null);
        EemsPayload eems = new EemsPayload(
                Map.of(
                        "UserType", "External",
                        "ExternalFirm", "Global_Issuer_PLC",
                        "Role", "ISSUER",
                        "Groups", List.of("debt_issuance_ext")
                ),
                Map.of(
                        "Issuance_Mgmt", List.of("View"),
                        "Trade_Settlement_Mgmt", List.of("View")
                )
        );
        MfeContext mfe = new MfeContext(
                List.of("DG_EMEA_DIRECT_ISSUANCE"),
                true,
                false,
                Map.of(
                        "Issuance_Mgmt", List.of("Create"),
                        "Trade_Settlement_Mgmt", List.of("Check_L1")
                )
        );

        assertTrue(eval(IasCapabilities.MENU_ISSUANCE_DIRECT, profile, eems, mfe).allowed());
        assertTrue(eval("ui:action:issuance:create", profile, eems, mfe).allowed());
        assertTrue(eval("ui:action:trade-settlement:check_l1", profile, eems, mfe).allowed());
        // Not elevated -> still denied
        assertFalse(eval("ui:action:issuance:delete", profile, eems, mfe).allowed());
        // Manual trade strictly DEALER only
        assertFalse(eval(IasCapabilities.FEATURE_MANUAL_TRADE, profile, eems, mfe).allowed());
    }

    @Test
    @DisplayName("External MFE elevation cannot exceed EEMS Group delegable ceiling")
    void externalElevationRespectsGroupCeiling() {
        UserProfile profile = new UserProfile("auditor_ext", "EMEA", "IAS", null);
        EemsPayload eems = new EemsPayload(
                Map.of(
                        "UserType", "External",
                        "ExternalFirm", "Audit_LLP",
                        "Role", "AUDITOR",
                        "Groups", List.of("external_portal_access") // ceiling: Export only
                ),
                Map.of("Reports", List.of("View"))
        );
        MfeContext mfe = new MfeContext(
                List.of("DG_AUDIT"),
                false,
                false,
                Map.of("Reports", List.of("Export", "Create"))
        );

        assertTrue(eval("ui:action:reports:export", profile, eems, mfe).allowed());
        assertFalse(eval("ui:action:reports:create", profile, eems, mfe).allowed());
    }

    @Test
    @DisplayName("External DEALER gets Manual Trade and Placing Dealer payment restriction flag")
    void externalDealerFeatures() {
        UserProfile profile = new UserProfile("dealer_emea", "EMEA", "IAS", null);
        EemsPayload eems = new EemsPayload(
                Map.of(
                        "UserType", "External",
                        "ExternalFirm", "Apex_Dealer_Bank",
                        "Role", "DEALER",
                        "Groups", List.of("debt_issuance_ext")
                ),
                Map.of(
                        "Issuance_Mgmt", List.of("View"),
                        "Payments", List.of("View")
                )
        );
        MfeContext restrictedMfe = new MfeContext(List.of("DG_PLACING_DEALER"), false, true, Map.of());
        MfeContext unrestrictedMfe = new MfeContext(List.of("DG_DEALER"), false, false, Map.of());

        assertTrue(eval(IasCapabilities.FEATURE_MANUAL_TRADE, profile, eems, restrictedMfe).allowed());
        assertTrue(eval(IasCapabilities.FEATURE_PLACING_DEALER_PAYMENT_RESTRICTED, profile, eems, restrictedMfe).allowed());
        assertFalse(eval(IasCapabilities.FEATURE_PLACING_DEALER_PAYMENT_RESTRICTED, profile, eems, unrestrictedMfe).allowed());
    }

    @Test
    @DisplayName("External BONDHOLDER with Direct Issuance Data Group gets Direct Issuance but not Manual Trade")
    void externalBondholderDirectIssuance() {
        UserProfile profile = new UserProfile("bondholder_small", "EMEA", "IAS", null);
        EemsPayload eems = new EemsPayload(
                Map.of(
                        "UserType", "External",
                        "ExternalFirm", "Small_Investor_Fund",
                        "Role", "BONDHOLDER",
                        "Groups", List.of("debt_issuance_ext")
                ),
                Map.of("Issuance_Mgmt", List.of("View"))
        );
        MfeContext mfe = new MfeContext(List.of("DG_DIRECT_ISSUANCE_NON_EPIM"), true, false, Map.of());

        assertTrue(eval(IasCapabilities.MENU_ISSUANCE_DIRECT, profile, eems, mfe).allowed());
        assertFalse(eval(IasCapabilities.FEATURE_MANUAL_TRADE, profile, eems, mfe).allowed());
    }

    @Test
    @DisplayName("Internal OPERATIONS Clerk / Supervisor / Super User profiles honor exact EEMS actions and Direct Issuance")
    void internalOperationsProfiles() {
        UserProfile clerkProfile = new UserProfile("ops_clerk", "EMEA", "IAS", "Global_Issuer_PLC");
        EemsPayload clerkEems = new EemsPayload(
                Map.of(
                        "UserType", "Internal",
                        "FunctionalUnit", "OPERATIONS",
                        "Groups", List.of("debt_issuance_ops")
                ),
                Map.of("Issuance_Mgmt", List.of("View", "Create", "Modify"))
        );

        assertTrue(eval(IasCapabilities.MENU_ISSUANCE_DIRECT, clerkProfile, clerkEems, MfeContext.empty()).allowed());
        assertTrue(eval("ui:action:issuance:create", clerkProfile, clerkEems, MfeContext.empty()).allowed());
        assertFalse(eval("ui:action:issuance:check_l1", clerkProfile, clerkEems, MfeContext.empty()).allowed());
        assertFalse(eval("ui:action:issuance:delete", clerkProfile, clerkEems, MfeContext.empty()).allowed());
        assertFalse(eval(IasCapabilities.FEATURE_MANUAL_TRADE, clerkProfile, clerkEems, MfeContext.empty()).allowed());
        assertFalse(eval("ui:action:issuance:admin", clerkProfile, clerkEems, MfeContext.empty()).allowed());

        UserProfile superUserProfile = new UserProfile("ops_superuser", "EMEA", "IAS", null);
        EemsPayload superUserEems = new EemsPayload(
                Map.of(
                        "UserType", "Internal",
                        "FunctionalUnit", "OPERATIONS",
                        "Groups", List.of("debt_issuance_ops", "payments_ops")
                ),
                Map.of(
                        "Issuance_Mgmt", List.of("View", "Create", "Modify", "Delete", "Check_L1", "Check_L2", "Export"),
                        "Payments", List.of("View", "Create", "Modify", "Check_L1", "Check_L2", "Export")
                )
        );
        assertTrue(eval("ui:action:issuance:check_l2", superUserProfile, superUserEems, MfeContext.empty()).allowed());
        assertTrue(eval("ui:action:payments:check_l2", superUserProfile, superUserEems, MfeContext.empty()).allowed());
        assertFalse(eval("ui:action:payments:delete", superUserProfile, superUserEems, MfeContext.empty()).allowed());

        // Phase 1.1 v2.5 addendum: GIDA-assigned fine-grained user_entitlements elevate internal OPS users
        UserProfile namClerkProfile = new UserProfile("ops_clerk_nam", "NAM", "IAS", null);
        EemsPayload namClerkEems = new EemsPayload(
                Map.of(
                        "UserType", "Internal",
                        "FunctionalUnit", "OPERATIONS",
                        "Groups", List.of("debt_issuance_ops")
                ),
                Map.of("Issuance_Mgmt", List.of("View"))
        );
        MfeContext gidaElevatedMfe = new MfeContext(
                List.of("DG_NAM_US_CP_MTN"),
                true,
                false,
                Map.of("Issuance_Mgmt", List.of("Create", "Check_L1"))
        );
        assertFalse(eval("ui:action:issuance:create", namClerkProfile, namClerkEems, MfeContext.empty()).allowed());
        assertTrue(eval("ui:action:issuance:create", namClerkProfile, namClerkEems, gidaElevatedMfe).allowed());
        assertTrue(eval("ui:action:issuance:check_l1", namClerkProfile, namClerkEems, gidaElevatedMfe).allowed());
    }

    @Test
    @DisplayName("MFE Admin roles get Admin rights; GIDA has zero business modules; IT_SUPPORT_RO is View-only")
    void mfeAdminAndItSupportRoles() {
        UserProfile gidaProfile = new UserProfile("mfe_admin_gida", "EMEA", "IAS", null);
        EemsPayload gidaEems = new EemsPayload(
                Map.of(
                        "UserType", "Internal",
                        "FunctionalUnit", "GIDA",
                        "Role", "MFE_ADMIN_GIDA",
                        "Groups", List.of("mfe_admin_gida")
                ),
                Map.of(
                        "MFE_Admin", List.of("Admin"),
                        "Dashboards", List.of("View") // Defensive SOD-03 check
                )
        );
        assertTrue(eval(IasCapabilities.MENU_ADMIN, gidaProfile, gidaEems, MfeContext.empty()).allowed());
        assertTrue(eval("ui:action:admin:admin", gidaProfile, gidaEems, MfeContext.empty()).allowed());
        assertFalse(eval(IasCapabilities.MENU_DASHBOARD, gidaProfile, gidaEems, MfeContext.empty()).allowed());
        assertFalse(eval("ui:action:dashboards:view", gidaProfile, gidaEems, MfeContext.empty()).allowed());

        UserProfile itSupportProfile = new UserProfile("it_support_ro", "EMEA", "IAS", null);
        EemsPayload itSupportEems = new EemsPayload(
                Map.of(
                        "UserType", "Internal",
                        "FunctionalUnit", "IT_SUPPORT",
                        "Role", "IT_SUPPORT_RO",
                        "Groups", List.of("it_support_ro")
                ),
                Map.of(
                        "MFE_Admin", List.of("View"),
                        "Dashboards", List.of("View")
                )
        );
        assertTrue(eval(IasCapabilities.MENU_ADMIN, itSupportProfile, itSupportEems, MfeContext.empty()).allowed());
        assertTrue(eval("ui:action:admin:view", itSupportProfile, itSupportEems, MfeContext.empty()).allowed());
        assertFalse(eval("ui:action:admin:admin", itSupportProfile, itSupportEems, MfeContext.empty()).allowed());
    }

    @Test
    @DisplayName("Unknown capability returns explicit deny with mappingVersion")
    void unknownCapabilityIsDenied() {
        UserProfile profile = new UserProfile("ops_clerk", "EMEA", "IAS", null);
        Decision decision = eval("ui:unknown:capability", profile, EemsPayload.empty(), MfeContext.empty());

        assertFalse(decision.allowed());
        assertEquals(IasPhase1Mappings.MAPPING_VERSION, decision.mappingVersion());
        assertTrue(decision.missing().contains("capability:ui:unknown:capability"));
    }

    private Decision eval(String capability, UserProfile profile, EemsPayload eems, MfeContext mfe) {
        return evaluator.evaluate(new CapabilityRequest(capability, profile, eems, mfe));
    }
}
