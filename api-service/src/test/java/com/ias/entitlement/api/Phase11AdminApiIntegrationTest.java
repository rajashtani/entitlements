package com.ias.entitlement.api;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class Phase11AdminApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbcClient;

    @Test
    @DisplayName("Static data endpoint enforces PRODUCT/DEALER/ISSUING_AGENCY allowlist and uniform envelope")
    void staticDataAllowlistAndEnvelope() throws Exception {
        mockMvc.perform(get("/api/v1/static-data/PRODUCT")
                        .param("region", "NAM")
                        .header("X-User-LoginId", "mfe_admin_biz_nam"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(3))))
                .andExpect(jsonPath("$[0].id", is("PRD-NAM-CP")))
                .andExpect(jsonPath("$[0].region", is("NAM")))
                .andExpect(jsonPath("$[0].active", is(true)));

        mockMvc.perform(get("/api/v1/static-data/UNKNOWN_TYPE")
                        .header("X-User-LoginId", "mfe_admin_biz"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.errorCode", is("invalid-static-data-type")));
    }

    @Test
    @DisplayName("Typeahead search enforces min 3 chars, max 25 results, and firm scoping for MFE_ADMIN_EXT")
    void typeaheadSearchMinCharsAndFirmScoping() throws Exception {
        // Less than 3 chars -> 400 ProblemDetail
        mockMvc.perform(get("/api/v1/users/search")
                        .param("q", "is")
                        .header("X-User-LoginId", "mfe_admin_gida"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status", is(400)));

        // GIDA can search across internal and external users
        mockMvc.perform(get("/api/v1/users/search")
                        .param("q", "ops_")
                        .header("X-User-LoginId", "mfe_admin_gida"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(4))));

        // MFE_ADMIN_EXT (Global_Issuer_PLC) sees ONLY own firm users
        mockMvc.perform(get("/api/v1/users/search")
                        .param("q", "emea")
                        .header("X-User-LoginId", "mfe_admin_ext"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].externalFirm", everyItem(is("Global_Issuer_PLC"))))
                .andExpect(jsonPath("$[*].loginId", not(hasItem("dealer_emea"))));

        // Firm search >= 3 chars
        mockMvc.perform(get("/api/v1/firms/search")
                        .param("q", "Global")
                        .header("X-User-LoginId", "mfe_admin_gida"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].firmId", is("Global_Issuer_PLC")))
                .andExpect(jsonPath("$[0].makerCheckerEnabled", is(true)));
    }

    @Test
    @DisplayName("MFE_ADMIN_BIZ Data Group lifecycle: create, delete draft, 409 on active delete, versioned edit vN->vN+1, SOD-02, deactivate")
    void bizAdminDataGroupLifecycleAndVersioning() throws Exception {
        // 1. GIDA cannot create Data Groups (403)
        mockMvc.perform(post("/api/v1/data-groups")
                        .header("X-User-LoginId", "mfe_admin_gida")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "groupCode": "DG_FORBIDDEN",
                                  "name": "Forbidden Group",
                                  "region": "NAM",
                                  "items": [{"staticDataType": "PRODUCT", "staticDataId": "PRD-NAM-CP"}]
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        // 1b. Static data type filtering (?staticDataType=PRODUCT|ISSUING_AGENCY|DEALER) & homogeneous validation
        mockMvc.perform(get("/api/v1/data-groups")
                        .param("staticDataType", "PRODUCT")
                        .header("X-User-LoginId", "mfe_admin_biz_nam"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$[*].staticDataType", everyItem(is("PRODUCT"))))
                .andExpect(jsonPath("$[*].id", hasItem("DG_NAM_US_CP_MTN")));

        mockMvc.perform(get("/api/v1/data-groups")
                        .param("staticDataType", "ISSUING_AGENCY")
                        .header("X-User-LoginId", "mfe_admin_biz"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].staticDataType", everyItem(is("ISSUING_AGENCY"))))
                .andExpect(jsonPath("$[*].id", hasItem("DG_EMEA_STANDARD_ISSUER")))
                .andExpect(jsonPath("$[*].id", hasItem("DG_EMEA_DIRECT_ISSUANCE")))
                .andExpect(jsonPath("$[*].id", not(hasItem("DG_EMEA_PLACING_DEALER"))));

        mockMvc.perform(get("/api/v1/data-groups")
                        .param("staticDataType", "DEALER")
                        .header("X-User-LoginId", "mfe_admin_biz"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].staticDataType", everyItem(is("DEALER"))))
                .andExpect(jsonPath("$[*].id", hasItem("DG_EMEA_PLACING_DEALER")))
                .andExpect(jsonPath("$[*].id", not(hasItem("DG_EMEA_STANDARD_ISSUER"))));

        // Mixing ISSUING_AGENCY and DEALER in one Data Group is rejected with 400
        mockMvc.perform(post("/api/v1/data-groups")
                        .header("X-User-LoginId", "mfe_admin_biz")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "groupCode": "DG_MIXED_INVALID",
                                  "name": "Mixed Invalid Group",
                                  "region": "EMEA",
                                  "items": [
                                    {"staticDataType": "ISSUING_AGENCY", "staticDataId": "IA-EMEA-EUROCLEAR"},
                                    {"staticDataType": "DEALER", "staticDataId": "DLR-EMEA-APEX"}
                                  ]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("mixed-static-data-types-not-allowed")));

        // 2. Create new v1 Data Group in PENDING_APPROVAL, then hard-delete while PENDING_APPROVAL
        mockMvc.perform(post("/api/v1/data-groups")
                        .header("X-User-LoginId", "mfe_admin_biz_nam")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "groupCode": "DG_NAM_TEMP_DRAFT",
                                  "name": "NAM Temp Draft",
                                  "region": "NAM",
                                  "allowsDirectIssuance": true,
                                  "items": [{"staticDataType": "PRODUCT", "staticDataId": "PRD-NAM-CP"}]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id", is("DG_NAM_TEMP_DRAFT")))
                .andExpect(jsonPath("$.status", is("PENDING_APPROVAL")))
                .andExpect(jsonPath("$.version", is(1)));

        mockMvc.perform(delete("/api/v1/data-groups/DG_NAM_TEMP_DRAFT")
                        .header("X-User-LoginId", "mfe_admin_biz_nam"))
                .andExpect(status().isNoContent());

        // 3. Hard-deleting an ACTIVE Data Group returns 409 Conflict ProblemDetail
        mockMvc.perform(delete("/api/v1/data-groups/DG_NAM_US_CP_MTN")
                        .header("X-User-LoginId", "mfe_admin_biz_nam"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status", is(409)));

        // 4. Versioned edit on ACTIVE DG_EMEA_DIRECT_ISSUANCE (v1) creates v2 PENDING_APPROVAL while v1 stays ACTIVE
        mockMvc.perform(put("/api/v1/data-groups/DG_EMEA_DIRECT_ISSUANCE")
                        .header("X-User-LoginId", "mfe_admin_biz")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "EMEA Non-EPIM Direct Issuance Expanded",
                                  "region": "EMEA",
                                  "groupType": "DIRECT_ISSUANCE",
                                  "allowsDirectIssuance": true,
                                  "placingDealerRestricted": false,
                                  "items": [
                                    {"staticDataType": "ISSUING_AGENCY", "staticDataId": "IA-EMEA-LON-IPA"},
                                    {"staticDataType": "ISSUING_AGENCY", "staticDataId": "IA-EMEA-DUB-IPA"},
                                    {"staticDataType": "ISSUING_AGENCY", "staticDataId": "IA-EMEA-LUX-IPA"}
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is("DG_EMEA_DIRECT_ISSUANCE_V2")))
                .andExpect(jsonPath("$.version", is(2)))
                .andExpect(jsonPath("$.staticDataType", is("ISSUING_AGENCY")))
                .andExpect(jsonPath("$.parentGroupId", is("DG_EMEA_DIRECT_ISSUANCE")))
                .andExpect(jsonPath("$.status", is("PENDING_APPROVAL")));

        // Verify v1 remains ACTIVE while v2 is pending
        String v1StatusBefore = jdbcClient.sql("SELECT status FROM mfe_data_groups WHERE id = 'DG_EMEA_DIRECT_ISSUANCE'")
                .query(String.class)
                .single();
        assertEquals("ACTIVE", v1StatusBefore);

        // 5. SOD-02: Maker mfe_admin_biz CANNOT self-approve v2
        mockMvc.perform(post("/api/v1/approvals/DG_EMEA_DIRECT_ISSUANCE_V2/approve")
                        .header("X-User-LoginId", "mfe_admin_biz"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.rule", is("SOD-02")))
                .andExpect(jsonPath("$.reason", containsString("Maker_ID == Checker_ID")));

        // 6. Checker mfe_admin_biz_checker approves v2 -> v2 becomes ACTIVE, v1 becomes SUPERSEDED
        mockMvc.perform(post("/api/v1/approvals/DG_EMEA_DIRECT_ISSUANCE_V2/approve")
                        .header("X-User-LoginId", "mfe_admin_biz_checker"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.newStatus", is("ACTIVE")));

        String v1StatusAfter = jdbcClient.sql("SELECT status FROM mfe_data_groups WHERE id = 'DG_EMEA_DIRECT_ISSUANCE'")
                .query(String.class)
                .single();
        String v2StatusAfter = jdbcClient.sql("SELECT status FROM mfe_data_groups WHERE id = 'DG_EMEA_DIRECT_ISSUANCE_V2'")
                .query(String.class)
                .single();
        assertEquals("SUPERSEDED", v1StatusAfter);
        assertEquals("ACTIVE", v2StatusAfter);

        // 7. Deactivate hides Data Group from GET responses
        mockMvc.perform(post("/api/v1/data-groups/DG_NAM_US_CP_MTN/deactivate")
                        .header("X-User-LoginId", "mfe_admin_biz_nam"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isActive", is(false)));

        mockMvc.perform(get("/api/v1/data-groups")
                        .param("region", "NAM")
                        .header("X-User-LoginId", "mfe_admin_biz_nam"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", not(hasItem("DG_NAM_US_CP_MTN"))));
    }

    @Test
    @DisplayName("MFE_ADMIN_GIDA enforces EEMS Group ceilings, EMEA/NAM assignment rules, and internal user fine-grained entitlements")
    void gidaCeilingsAssignmentsAndInternalUserEntitlements() throws Exception {
        // 1. Euro_Counsel_LLP is bound to external_portal_access (ceiling: Export only) -> Create must fail 400
        mockMvc.perform(put("/api/v1/firms/Euro_Counsel_LLP/entitlements")
                        .header("X-User-LoginId", "mfe_admin_gida")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "entitlementCodes": ["ui:action:issuance:create"]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("exceeds-eems-group-ceiling")));

        // 2. EMEA Data Group cannot be assigned to an Internal user
        mockMvc.perform(post("/api/v1/assignments/data-groups")
                        .header("X-User-LoginId", "mfe_admin_gida")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetType": "USER",
                                  "userId": "ops_clerk",
                                  "dataGroupId": "DG_EMEA_STANDARD_ISSUER"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("emea-internal-assignment-not-allowed")));

        // 3. NAM Data Group CAN be assigned to Internal user ops_clerk_nam
        mockMvc.perform(post("/api/v1/assignments/data-groups")
                        .header("X-User-LoginId", "mfe_admin_gida")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetType": "USER",
                                  "userId": "ops_clerk_nam",
                                  "dataGroupId": "DG_NAM_US_CP_MTN"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("PENDING_APPROVAL")));

        // 4. GIDA assigns fine-grained entitlement ui:action:issuance:create to internal user ops_clerk_nam
        mockMvc.perform(get("/api/v1/me/capabilities")
                        .header("X-User-LoginId", "ops_clerk_nam"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decisions['ui:action:issuance:create'].allowed", is(false)));

        mockMvc.perform(put("/api/v1/users/ops_clerk_nam/entitlements")
                        .header("X-User-LoginId", "mfe_admin_gida")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "entitlementCodes": ["ui:action:issuance:create"]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingEntitlements", hasItem("ui:action:issuance:create")));

        // Self-approval blocked (SOD-02)
        mockMvc.perform(post("/api/v1/approvals/USER_ENT:ops_clerk_nam/approve")
                        .header("X-User-LoginId", "mfe_admin_gida"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.rule", is("SOD-02")));

        // GIDA Checker approves -> ops_clerk_nam immediately gains ui:action:issuance:create
        mockMvc.perform(post("/api/v1/approvals/USER_ENT:ops_clerk_nam/approve")
                        .header("X-User-LoginId", "mfe_admin_gida_checker"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.newStatus", is("ACTIVE")));

        mockMvc.perform(get("/api/v1/me/capabilities")
                        .header("X-User-LoginId", "ops_clerk_nam"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decisions['ui:action:issuance:create'].allowed", is(true)));

        // Staging removal of an active entitlement populates pendingRemovals while remaining active until approved
        mockMvc.perform(put("/api/v1/users/ops_clerk_nam/entitlements")
                        .header("X-User-LoginId", "mfe_admin_gida")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "entitlementCodes": []
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeEntitlements", hasItem("ui:action:issuance:create")))
                .andExpect(jsonPath("$.pendingEntitlements", hasSize(0)))
                .andExpect(jsonPath("$.pendingRemovals", hasItem("ui:action:issuance:create")));

        // Re-checking and re-submitting cancels the pending removal back to ACTIVE
        mockMvc.perform(put("/api/v1/users/ops_clerk_nam/entitlements")
                        .header("X-User-LoginId", "mfe_admin_gida")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "entitlementCodes": ["ui:action:issuance:create"]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeEntitlements", hasItem("ui:action:issuance:create")))
                .andExpect(jsonPath("$.pendingRemovals", hasSize(0)));
    }

    @Test
    @DisplayName("MFE_ADMIN_EXT enforces firm ceiling, conditional maker_checker_enabled, subsetting, and fail-closed user disablement")
    void extAdminConditionalMakerCheckerSubsettingAndDisablement() throws Exception {
        // 1. Cannot grant entitlement outside Global_Issuer_PLC's active firm_entitlements ceiling
        mockMvc.perform(put("/api/v1/users/gi_treasury_analyst/entitlements")
                        .header("X-User-LoginId", "mfe_admin_ext")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "entitlementCodes": ["ui:action:issuance:delete"]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("exceeds-firm-entitlement-ceiling")));

        // 2. Global_Issuer_PLC has maker_checker_enabled=true -> assignment goes to PENDING_APPROVAL
        mockMvc.perform(put("/api/v1/users/gi_treasury_analyst/entitlements")
                        .header("X-User-LoginId", "mfe_admin_ext")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "entitlementCodes": ["ui:action:issuance:create", "ui:action:reports:export"]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.makerCheckerRequired", is(true)))
                .andExpect(jsonPath("$.pendingEntitlements", hasSize(2)))
                .andExpect(jsonPath("$.activeEntitlements", hasSize(0)));

        // Different MFE_ADMIN_EXT in Global_Issuer_PLC approves
        mockMvc.perform(post("/api/v1/approvals/USER_ENT:gi_treasury_analyst/approve")
                        .header("X-User-LoginId", "mfe_admin_ext_checker"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.newStatus", is("ACTIVE")));

        // 3. Apex_Dealer_Bank has maker_checker_enabled=false -> activates IMMEDIATELY without approval queue
        mockMvc.perform(put("/api/v1/users/apex_syndicate_trader/entitlements")
                        .header("X-User-LoginId", "mfe_admin_ext_apex")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "entitlementCodes": ["ui:action:trade-settlement:create"]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.makerCheckerRequired", is(false)))
                .andExpect(jsonPath("$.activeEntitlements", hasItem("ui:action:trade-settlement:create")))
                .andExpect(jsonPath("$.pendingEntitlements", hasSize(0)));

        // 4. Data Group subsetting in Apex_Dealer_Bank (immediate activation)
        mockMvc.perform(post("/api/v1/assignments/data-groups")
                        .header("X-User-LoginId", "mfe_admin_ext_apex")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetType": "USER",
                                  "userId": "apex_syndicate_trader",
                                  "dataGroupId": "DG_EMEA_PLACING_DEALER",
                                  "subsetItemIds": ["DLR-EMEA-APEX", "DLR-EMEA-DB"]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ACTIVE")))
                .andExpect(jsonPath("$.subsetItemIds", hasSize(2)));

        // 5. Proactive User Disablement -> fail-closed lockout on /me/capabilities AND protected endpoints
        mockMvc.perform(post("/api/v1/users/gi_treasury_analyst/disable")
                        .header("X-User-LoginId", "mfe_admin_ext"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isDisabled", is(true)));

        mockMvc.perform(get("/api/v1/me/capabilities")
                        .header("X-User-LoginId", "gi_treasury_analyst"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userDisabled", is(true)))
                .andExpect(jsonPath("$.decisions['ui:menu:dashboard'].allowed", is(false)))
                .andExpect(jsonPath("$.decisions['ui:menu:dashboard'].reason", is("USER_DISABLED_BY_FIRM_ADMIN")))
                .andExpect(jsonPath("$.decisions['ui:action:issuance:create'].allowed", is(false)))
                .andExpect(jsonPath("$.decisions['ui:action:issuance:create'].reason", is("USER_DISABLED_BY_FIRM_ADMIN")));

        // Verify audit trail rows were written
        Integer disableAudits = jdbcClient.sql(
                        "SELECT COUNT(*) FROM entitlement_audit_log WHERE action = 'DISABLE_FIRM_USER' AND record_id = 'gi_treasury_analyst'")
                .query(Integer.class)
                .single();
        assertTrue(disableAudits != null && disableAudits >= 1);
    }

    @Test
    @DisplayName("IT_SUPPORT_RO can read all admin endpoints without 403 but is blocked on any write")
    void itSupportReadOnlyAccess() throws Exception {
        mockMvc.perform(get("/api/v1/data-groups").header("X-User-LoginId", "it_support_ro"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/firms/Global_Issuer_PLC/settings").header("X-User-LoginId", "it_support_ro"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/firms/Global_Issuer_PLC/entitlements").header("X-User-LoginId", "it_support_ro"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/users/issuer_emea_elevated/entitlements").header("X-User-LoginId", "it_support_ro"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/approvals/pending").header("X-User-LoginId", "it_support_ro"))
                .andExpect(status().isOk());

        // Any mutation returns 403 RFC 9457 ProblemDetail
        mockMvc.perform(put("/api/v1/firms/Global_Issuer_PLC/settings")
                        .header("X-User-LoginId", "it_support_ro")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"makerCheckerEnabled\": false}"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.capability", is("ui:action:admin:admin")));
    }

    @Test
    @DisplayName("Data Groups search (?q=) enforces min 3 chars, matches metadata & assigned items, and supports IT_SUPPORT_RO")
    void dataGroupSearchMinCharsAndFiltering() throws Exception {
        // Less than 3 chars -> 400 ProblemDetail
        mockMvc.perform(get("/api/v1/data-groups")
                        .param("q", "DG")
                        .header("X-User-LoginId", "mfe_admin_biz"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode", is("search-query-too-short")));

        // Search by group code / name substring for MFE_ADMIN_BIZ
        mockMvc.perform(get("/api/v1/data-groups")
                        .param("q", "PLACING")
                        .header("X-User-LoginId", "mfe_admin_biz"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem("DG_EMEA_PLACING_DEALER")))
                .andExpect(jsonPath("$[*].id", not(hasItem("DG_NAM_US_CP_MTN"))));

        // Search by assigned static data item ID/name combined with staticDataType & region
        mockMvc.perform(get("/api/v1/data-groups")
                        .param("region", "EMEA")
                        .param("staticDataType", "ISSUING_AGENCY")
                        .param("q", "EUROCLEAR")
                        .header("X-User-LoginId", "it_support_ro"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$[*].staticDataType", everyItem(is("ISSUING_AGENCY"))))
                .andExpect(jsonPath("$[*].id", hasItem("DG_EMEA_STANDARD_ISSUER")));
    }
}
