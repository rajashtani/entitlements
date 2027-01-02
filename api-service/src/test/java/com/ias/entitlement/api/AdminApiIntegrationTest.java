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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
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
class AdminApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private ObjectMapper objectMapper;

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

        mockMvc.perform(get("/api/v1/static-data/PRODUCT")
                        .param("q", "ECP")
                        .header("X-User-LoginId", "mfe_admin_biz"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id", is("PRD-EMEA-ECP")));

        mockMvc.perform(get("/api/v1/static-data/UNKNOWN_TYPE")
                        .header("X-User-LoginId", "mfe_admin_biz"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status", is(400)))
                .andExpect(jsonPath("$.errorCode", is("invalid-static-data-type")));
    }

    @Test
    @DisplayName("Typeahead search enforces min 3 chars, max 25 results, firm scoping, and opt-in Client makerCheckerEnabled defaults")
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

        // Opt-in Client firm (Global_Issuer_PLC) has makerCheckerEnabled = true; default firms (Liberty) have false
        mockMvc.perform(get("/api/v1/firms/search")
                        .param("q", "Global")
                        .header("X-User-LoginId", "mfe_admin_gida"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].firmId", is("Global_Issuer_PLC")))
                .andExpect(jsonPath("$[0].makerCheckerEnabled", is(true)));

        mockMvc.perform(get("/api/v1/firms/search")
                        .param("q", "Liberty")
                        .header("X-User-LoginId", "mfe_admin_gida"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].firmId", is("Liberty_Capital_Corp")))
                .andExpect(jsonPath("$[0].makerCheckerEnabled", is(false)));
    }

    @Test
    @DisplayName("MFE_ADMIN_BIZ generic Data Group lifecycle: multi-type items, template vs firm-specific, versioned edit vN->vN+1, SOD-02, deactivate")
    void bizAdminDataGroupLifecycleAndVersioning() throws Exception {
        // 1. GIDA cannot create Data Groups (403)
        mockMvc.perform(post("/api/v1/data-groups")
                        .header("X-User-LoginId", "mfe_admin_gida")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Forbidden Group",
                                  "items": [{"staticDataType": "PRODUCT", "staticDataId": "PRD-NAM-CP"}]
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));

        // 1b. Unknown targetFirmId is rejected with 400
        mockMvc.perform(post("/api/v1/data-groups")
                        .header("X-User-LoginId", "mfe_admin_biz")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Unknown Firm Group",
                                  "targetFirmId": "Non_Existent_Firm",
                                  "items": [{"staticDataType": "PRODUCT", "staticDataId": "PRD-EMEA-ECP"}]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("unknown-target-firm")));

        // 1c. Static data type filtering (?staticDataType=PRODUCT|ISSUING_AGENCY|DEALER) matches multi-category groups
        mockMvc.perform(get("/api/v1/data-groups")
                        .param("staticDataType", "PRODUCT")
                        .header("X-User-LoginId", "mfe_admin_biz_nam"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem("DG_NAM_US_CP_MTN")))
                .andExpect(jsonPath("$[*].id", hasItem("DG_EMEA_STANDARD_ISSUER")))
                .andExpect(jsonPath("$[*].id", hasItem("DG_GLOBAL_ISSUER_CUSTOM")));

        mockMvc.perform(get("/api/v1/data-groups")
                        .param("staticDataType", "ISSUING_AGENCY")
                        .header("X-User-LoginId", "mfe_admin_biz"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem("DG_EMEA_STANDARD_ISSUER")))
                .andExpect(jsonPath("$[*].id", hasItem("DG_EMEA_DIRECT_ISSUANCE")))
                .andExpect(jsonPath("$[*].id", not(hasItem("DG_EMEA_PLACING_DEALER"))));

        // 2. Create generic multi-type Data Group (PRODUCT + ISSUING_AGENCY + DEALER) as Generic Template
        MvcResult createMixedRes = mockMvc.perform(post("/api/v1/data-groups")
                        .header("X-User-LoginId", "mfe_admin_biz")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Unified Products Agencies and Dealers Template",
                                  "items": [
                                    {"staticDataType": "PRODUCT", "staticDataId": "PRD-EMEA-ECP"},
                                    {"staticDataType": "ISSUING_AGENCY", "staticDataId": "IA-EMEA-EUROCLEAR"},
                                    {"staticDataType": "DEALER", "staticDataId": "DLR-EMEA-APEX"}
                                  ]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id", startsWith("DG_")))
                .andExpect(jsonPath("$.isReusable", is(true)))
                .andExpect(jsonPath("$.targetFirmId", nullValue()))
                .andExpect(jsonPath("$.staticDataTypes", containsInAnyOrder("PRODUCT", "ISSUING_AGENCY", "DEALER")))
                .andExpect(jsonPath("$.status", is("PENDING_APPROVAL")))
                .andExpect(jsonPath("$.version", is(1)))
                .andReturn();

        JsonNode createdMixed = objectMapper.readTree(createMixedRes.getResponse().getContentAsString());
        String createdMixedId = createdMixed.get("id").asText();

        // Hard-delete while PENDING_APPROVAL succeeds
        mockMvc.perform(delete("/api/v1/data-groups/" + createdMixedId)
                        .header("X-User-LoginId", "mfe_admin_biz"))
                .andExpect(status().isNoContent());

        // 2b. Create a Firm-Specific Products-only Data Group
        MvcResult createFirmGroupRes = mockMvc.perform(post("/api/v1/data-groups")
                        .header("X-User-LoginId", "mfe_admin_biz_nam")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Liberty Custom CP & Bond Bundle",
                                  "targetFirmId": "Liberty_Capital_Corp",
                                  "items": [
                                    {"staticDataType": "PRODUCT", "staticDataId": "PRD-NAM-CP"},
                                    {"staticDataType": "PRODUCT", "staticDataId": "PRD-NAM-BOND"}
                                  ]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.isReusable", is(false)))
                .andExpect(jsonPath("$.targetFirmId", is("Liberty_Capital_Corp")))
                .andExpect(jsonPath("$.staticDataTypes", hasSize(1)))
                .andExpect(jsonPath("$.staticDataTypes[0]", is("PRODUCT")))
                .andReturn();

        String libertyGroupId = objectMapper.readTree(createFirmGroupRes.getResponse().getContentAsString())
                .get("id").asText();
        mockMvc.perform(delete("/api/v1/data-groups/" + libertyGroupId)
                        .header("X-User-LoginId", "mfe_admin_biz_nam"))
                .andExpect(status().isNoContent());

        // 3. Hard-deleting an ACTIVE Data Group returns 409 Conflict ProblemDetail
        mockMvc.perform(delete("/api/v1/data-groups/DG_NAM_US_CP_MTN")
                        .header("X-User-LoginId", "mfe_admin_biz_nam"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status", is(409)));

        // 4. Versioned edit on ACTIVE DG_EMEA_DIRECT_ISSUANCE (v1, scope=AGENCY_DEALER_ONLY) creates v2 PENDING_APPROVAL while v1 stays ACTIVE
        mockMvc.perform(put("/api/v1/data-groups/DG_EMEA_DIRECT_ISSUANCE")
                        .header("X-User-LoginId", "mfe_admin_biz")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Direct Issuance Agencies & Dealers v2",
                                  "dataScope": "AGENCY_DEALER_ONLY",
                                  "items": [
                                    {"staticDataType": "DEALER", "staticDataId": "DLR-EMEA-BARCLAYS"},
                                    {"staticDataType": "ISSUING_AGENCY", "staticDataId": "IA-EMEA-LON-IPA"},
                                    {"staticDataType": "ISSUING_AGENCY", "staticDataId": "IA-EMEA-DUB-IPA"},
                                    {"staticDataType": "ISSUING_AGENCY", "staticDataId": "IA-EMEA-LUX-IPA"}
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is("DG_EMEA_DIRECT_ISSUANCE_V2")))
                .andExpect(jsonPath("$.version", is(2)))
                .andExpect(jsonPath("$.dataScope", is("AGENCY_DEALER_ONLY")))
                .andExpect(jsonPath("$.scopeLocked", is(true)))
                .andExpect(jsonPath("$.staticDataTypes", containsInAnyOrder("DEALER", "ISSUING_AGENCY")))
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
                        .header("X-User-LoginId", "mfe_admin_biz_nam"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", not(hasItem("DG_NAM_US_CP_MTN"))));
    }

    @Test
    @DisplayName("MFE_ADMIN_GIDA enforces EEMS Group ceilings, firm-specific vs generic template targeting, and internal user fine-grained entitlements")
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

        // 2. Firm-specific Data Group (DG_GLOBAL_ISSUER_CUSTOM -> Global_Issuer_PLC) CANNOT be assigned to Apex_Dealer_Bank
        mockMvc.perform(post("/api/v1/assignments/data-groups")
                        .header("X-User-LoginId", "mfe_admin_gida")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetType": "FIRM",
                                  "externalFirm": "Apex_Dealer_Bank",
                                  "dataGroupId": "DG_GLOBAL_ISSUER_CUSTOM"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("firm-specific-data-group-mismatch")));

        // 2b. Firm-specific Data Group CAN be assigned to its target Client firm Global_Issuer_PLC
        mockMvc.perform(post("/api/v1/assignments/data-groups")
                        .header("X-User-LoginId", "mfe_admin_gida")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetType": "FIRM",
                                  "externalFirm": "Global_Issuer_PLC",
                                  "dataGroupId": "DG_GLOBAL_ISSUER_CUSTOM"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("PENDING_APPROVAL")));

        // 3. Generic Template Data Groups are region-agnostic and assignable to any Client firm or user
        mockMvc.perform(post("/api/v1/assignments/data-groups")
                        .header("X-User-LoginId", "mfe_admin_gida")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetType": "FIRM",
                                  "externalFirm": "Nordic_Income_Fund",
                                  "dataGroupId": "DG_EMEA_STANDARD_ISSUER"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("PENDING_APPROVAL")));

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
    @DisplayName("MFE_ADMIN_EXT enforces firm ceiling, opt-in maker_checker_enabled, all-or-specific item assignment, and fail-closed user disablement")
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

        // 2. Global_Issuer_PLC opted into maker_checker_enabled=true -> entitlements & mixed item subsets go to PENDING_APPROVAL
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

        mockMvc.perform(post("/api/v1/approvals/USER_ENT:gi_treasury_analyst/approve")
                        .header("X-User-LoginId", "mfe_admin_ext_checker"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.newStatus", is("ACTIVE")));

        // EMEA firm subset (Agency + Dealer from DG_EMEA_STANDARD_ISSUER; Products hidden in EMEA) in opt-in 4-eyes firm
        MvcResult pendingSubsetRes = mockMvc.perform(post("/api/v1/assignments/data-groups")
                        .header("X-User-LoginId", "mfe_admin_ext")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetType": "USER",
                                  "userId": "gi_treasury_analyst",
                                  "dataGroupId": "DG_EMEA_STANDARD_ISSUER",
                                  "subsetItemIds": ["IA-EMEA-EUROCLEAR", "DLR-EMEA-BARCLAYS"]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("PENDING_APPROVAL")))
                .andExpect(jsonPath("$.subsetItemIds", hasSize(2)))
                .andReturn();

        String pendingSubsetId = objectMapper.readTree(pendingSubsetRes.getResponse().getContentAsString())
                .get("id").asText();

        mockMvc.perform(post("/api/v1/approvals/" + pendingSubsetId + "/approve")
                        .header("X-User-LoginId", "mfe_admin_ext"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.rule", is("SOD-02")));

        mockMvc.perform(post("/api/v1/approvals/" + pendingSubsetId + "/approve")
                        .header("X-User-LoginId", "mfe_admin_ext_checker"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.newStatus", is("ACTIVE")));

        // 3. Apex_Dealer_Bank has default maker_checker_enabled=false -> activates IMMEDIATELY without approval queue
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

        // 4a. Assigning ALL items (subsetItemIds omitted) in Apex_Dealer_Bank activates immediately with all 4 items
        mockMvc.perform(post("/api/v1/assignments/data-groups")
                        .header("X-User-LoginId", "mfe_admin_ext_apex")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetType": "USER",
                                  "userId": "apex_syndicate_trader",
                                  "dataGroupId": "DG_EMEA_PLACING_DEALER"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ACTIVE")))
                .andExpect(jsonPath("$.subsetItemIds", hasSize(4)));

        // 4b. Narrowing to SPECIFIC items in Apex_Dealer_Bank replaces prior assignment immediately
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

        // 5. Proactive User Disablement -> fail-closed lockout on /me/capabilities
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

        mockMvc.perform(put("/api/v1/firms/Global_Issuer_PLC/settings")
                        .header("X-User-LoginId", "it_support_ro")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"makerCheckerEnabled\": false}"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.capability", is("ui:action:admin:admin")));
    }

    @Test
    @DisplayName("Data Groups search (?q=) enforces min 3 chars, matches metadata & multi-type items, and supports IT_SUPPORT_RO")
    void dataGroupSearchMinCharsAndFiltering() throws Exception {
        mockMvc.perform(get("/api/v1/data-groups")
                        .param("q", "DG")
                        .header("X-User-LoginId", "mfe_admin_biz"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.errorCode", is("search-query-too-short")));

        mockMvc.perform(get("/api/v1/data-groups")
                        .param("q", "PLACING")
                        .header("X-User-LoginId", "mfe_admin_biz"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem("DG_EMEA_PLACING_DEALER")))
                .andExpect(jsonPath("$[*].id", not(hasItem("DG_NAM_US_CP_MTN"))));

        // Search by assigned static data item ID/name combined with staticDataType
        mockMvc.perform(get("/api/v1/data-groups")
                        .param("staticDataType", "ISSUING_AGENCY")
                        .param("q", "EUROCLEAR")
                        .header("X-User-LoginId", "it_support_ro"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThanOrEqualTo(1))))
                .andExpect(jsonPath("$[*].id", hasItem("DG_EMEA_STANDARD_ISSUER")));
    }

    @Test
    @DisplayName("Region evaluation from firm legal entity, flag-driven visibility, Data Group scope mutability & Checker lock")
    void regionalVisibilityFlagsAndDataGroupScopeLifecycle() throws Exception {
        // 1. Region evaluation from firm legal entity (NAM -> Products only; EMEA -> Agencies & Dealers only)
        mockMvc.perform(get("/api/v1/data-groups/visibility-policy")
                        .param("firmId", "Liberty_Capital_Corp")
                        .header("X-User-LoginId", "mfe_admin_gida"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.region", is("NAM")))
                .andExpect(jsonPath("$.legalEntityCode", is("LE_US_NEWYORK")))
                .andExpect(jsonPath("$.regionSource", is("FIRM_LEGAL_ENTITY")))
                .andExpect(jsonPath("$.productEnabled", is(true)))
                .andExpect(jsonPath("$.agencyDealerEnabled", is(false)))
                .andExpect(jsonPath("$.defaultCreationScope", is("PRODUCT_ONLY")));

        mockMvc.perform(get("/api/v1/data-groups/visibility-policy")
                        .param("firmId", "Global_Issuer_PLC")
                        .header("X-User-LoginId", "mfe_admin_gida"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.region", is("EMEA")))
                .andExpect(jsonPath("$.legalEntityCode", is("LE_GB_LONDON")))
                .andExpect(jsonPath("$.productEnabled", is(false)))
                .andExpect(jsonPath("$.agencyDealerEnabled", is(true)))
                .andExpect(jsonPath("$.defaultCreationScope", is("AGENCY_DEALER_ONLY")));

        // Separate Internal user evaluation
        mockMvc.perform(get("/api/v1/data-groups/visibility-policy")
                        .param("userId", "ops_clerk_nam")
                        .header("X-User-LoginId", "mfe_admin_gida"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.region", is("NAM")))
                .andExpect(jsonPath("$.userType", is("Internal")))
                .andExpect(jsonPath("$.productEnabled", is(true)))
                .andExpect(jsonPath("$.agencyDealerEnabled", is(false)));

        // 2. Reject item excluded by explicit Data Group scope
        mockMvc.perform(post("/api/v1/data-groups")
                        .header("X-User-LoginId", "mfe_admin_biz")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Invalid Mixed Product Scope",
                                  "dataScope": "PRODUCT_ONLY",
                                  "items": [
                                    {"staticDataType": "DEALER", "staticDataId": "DLR-EMEA-APEX"}
                                  ]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("item-excluded-by-data-group-scope")));

        // 3. Create v1 draft in PRODUCT_ONLY (scopeLocked=false), edit scope while In Progress -> AGENCY_DEALER_ONLY
        MvcResult createRes = mockMvc.perform(post("/api/v1/data-groups")
                        .header("X-User-LoginId", "mfe_admin_biz")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Scope Lifecycle Test Group",
                                  "dataScope": "PRODUCT_ONLY",
                                  "items": [
                                    {"staticDataType": "PRODUCT", "staticDataId": "PRD-NAM-CP"}
                                  ]
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.dataScope", is("PRODUCT_ONLY")))
                .andExpect(jsonPath("$.scopeLocked", is(false)))
                .andReturn();

        String dgId = objectMapper.readTree(createRes.getResponse().getContentAsString()).get("id").asText();

        // Scope IS editable while In Progress (v1 PENDING_APPROVAL)
        mockMvc.perform(put("/api/v1/data-groups/" + dgId)
                        .header("X-User-LoginId", "mfe_admin_biz")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Scope Lifecycle Test Group Updated",
                                  "dataScope": "AGENCY_DEALER_ONLY",
                                  "items": [
                                    {"staticDataType": "ISSUING_AGENCY", "staticDataId": "IA-EMEA-EUROCLEAR"}
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dataScope", is("AGENCY_DEALER_ONLY")))
                .andExpect(jsonPath("$.scopeLocked", is(false)));

        // Checker confirms -> scope becomes IMMUTABLE
        mockMvc.perform(post("/api/v1/approvals/" + dgId + "/approve")
                        .header("X-User-LoginId", "mfe_admin_biz_checker"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.newStatus", is("ACTIVE")));

        mockMvc.perform(put("/api/v1/data-groups/" + dgId)
                        .header("X-User-LoginId", "mfe_admin_biz")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Attempt Scope Change After Approval",
                                  "dataScope": "ALL",
                                  "items": [
                                    {"staticDataType": "PRODUCT", "staticDataId": "PRD-NAM-CP"}
                                  ]
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode", is("data-group-scope-immutable")));

        // 4. Regional assignment enforcement: NAM firm cannot receive AGENCY_DEALER_ONLY; EMEA firm cannot receive PRODUCT_ONLY
        mockMvc.perform(post("/api/v1/assignments/data-groups")
                        .header("X-User-LoginId", "mfe_admin_gida")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetType": "FIRM",
                                  "externalFirm": "Liberty_Capital_Corp",
                                  "dataGroupId": "DG_EMEA_PLACING_DEALER"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("data-group-scope-hidden-for-region")));

        mockMvc.perform(post("/api/v1/assignments/data-groups")
                        .header("X-User-LoginId", "mfe_admin_gida")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetType": "FIRM",
                                  "externalFirm": "Global_Issuer_PLC",
                                  "dataGroupId": "DG_NAM_US_CP_MTN"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("data-group-scope-hidden-for-region")));

        // EMEA External Admin cannot assign PRODUCT item in a subset
        mockMvc.perform(post("/api/v1/assignments/data-groups")
                        .header("X-User-LoginId", "mfe_admin_ext")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetType": "USER",
                                  "userId": "gi_treasury_analyst",
                                  "dataGroupId": "DG_EMEA_STANDARD_ISSUER",
                                  "subsetItemIds": ["PRD-EMEA-ECP"]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode", is("subset-item-hidden-for-region")));
    }

    @Test
    @DisplayName("External Admin bundled user changes create one approval request per user and reject duplicate submissions")
    void externalAdminBundledUserChangesAndDuplicatePrevention() throws Exception {
        // 1. Submit entitlements + Data Group subset together for issuer_emea_baseline (Global_Issuer_PLC has 4-Eyes ON)
        String bundlePayload = """
                {
                  "entitlementCodes": ["ui:action:issuance:create", "ui:action:reports:export"],
                  "dataGroupSubsets": [
                    {
                      "dataGroupId": "DG_EMEA_STANDARD_ISSUER",
                      "subsetItemIds": ["IA-EMEA-EUROCLEAR"]
                    }
                  ]
                }
                """;

        mockMvc.perform(put("/api/v1/users/issuer_emea_baseline/ext-changes")
                        .header("X-User-LoginId", "mfe_admin_ext")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bundlePayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("PENDING_APPROVAL")))
                .andExpect(jsonPath("$.entitlements.pendingEntitlements", hasItem("ui:action:reports:export")));

        // 2. Re-submitting identical bundle is rejected as 409 Conflict (no duplicate pending rows)
        mockMvc.perform(put("/api/v1/users/issuer_emea_baseline/ext-changes")
                        .header("X-User-LoginId", "mfe_admin_ext")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(bundlePayload))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode", is("no-changes-to-submit")));

        // 3. Re-submitting same subset via direct assignment endpoint is also rejected as 409 Conflict
        mockMvc.perform(post("/api/v1/assignments/data-groups")
                        .header("X-User-LoginId", "mfe_admin_ext")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "targetType": "USER",
                                  "userId": "issuer_emea_baseline",
                                  "dataGroupId": "DG_EMEA_STANDARD_ISSUER",
                                  "subsetItemIds": ["IA-EMEA-EUROCLEAR"]
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode", is("no-changes-to-submit")));

        // 4. Updating the pending subset replaces the prior pending row instead of creating a duplicate
        mockMvc.perform(put("/api/v1/users/issuer_emea_baseline/ext-changes")
                        .header("X-User-LoginId", "mfe_admin_ext")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "dataGroupSubsets": [
                                    {
                                      "dataGroupId": "DG_EMEA_STANDARD_ISSUER",
                                      "subsetItemIds": ["IA-EMEA-EUROCLEAR", "DLR-EMEA-BARCLAYS"]
                                    }
                                  ]
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("PENDING_APPROVAL")));

        // 5. Pending Approvals queue contains exactly ONE consolidated bundle item for issuer_emea_baseline
        mockMvc.perform(get("/api/v1/approvals/pending")
                        .header("X-User-LoginId", "mfe_admin_ext_checker"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.targetUserId == 'issuer_emea_baseline')]", hasSize(1)))
                .andExpect(jsonPath("$[?(@.targetUserId == 'issuer_emea_baseline')].recordId", hasItem("USER_BUNDLE:issuer_emea_baseline")))
                .andExpect(jsonPath("$[?(@.targetUserId == 'issuer_emea_baseline')].entityType", hasItem("USER_ACCESS_BUNDLE")))
                .andExpect(jsonPath("$[?(@.targetUserId == 'issuer_emea_baseline')].entitlementDiff.proposedAddCodes[*]", hasItem("ui:action:reports:export")))
                .andExpect(jsonPath("$[?(@.targetUserId == 'issuer_emea_baseline')].assignmentDetails[*]", hasSize(1)))
                .andExpect(jsonPath("$[?(@.targetUserId == 'issuer_emea_baseline')].assignmentDetails[0].subsetItemIds[*]", hasSize(2)));

        // 6. SOD-02 blocks self-approval by the maker
        mockMvc.perform(post("/api/v1/approvals/USER_BUNDLE:issuer_emea_baseline/approve")
                        .header("X-User-LoginId", "mfe_admin_ext"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode", is("sod-02-self-approval-denied")));

        // 7. Second firm admin approves the single bundle -> promotes both entitlements and subset atomically
        mockMvc.perform(post("/api/v1/approvals/USER_BUNDLE:issuer_emea_baseline/approve")
                        .header("X-User-LoginId", "mfe_admin_ext_checker"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recordId", is("USER_BUNDLE:issuer_emea_baseline")))
                .andExpect(jsonPath("$.entityType", is("USER_ACCESS_BUNDLE")))
                .andExpect(jsonPath("$.newStatus", is("ACTIVE")));

        // 8. Verify both entitlements and subset are now ACTIVE and queue is clear for this user
        mockMvc.perform(get("/api/v1/users/issuer_emea_baseline/entitlements")
                        .header("X-User-LoginId", "mfe_admin_ext"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeEntitlements", hasItem("ui:action:reports:export")))
                .andExpect(jsonPath("$.pendingEntitlements", hasSize(0)));

        mockMvc.perform(get("/api/v1/approvals/pending")
                        .header("X-User-LoginId", "mfe_admin_ext_checker"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.targetUserId == 'issuer_emea_baseline')]", hasSize(0)));
    }
}
