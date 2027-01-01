package com.ias.entitlement.api;

import com.ias.entitlement.api.policy.PolicyJarLoader;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ApiServiceIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PolicyJarLoader policyJarLoader;

    @Autowired
    private JdbcClient jdbcClient;

    @Test
    @DisplayName("PolicyJarLoader dynamically loads compiled Kotlin JAR and verifies SHA-256")
    void policyJarLoadedDynamically() {
        assertEquals("ias-phase1-v2.4.0", policyJarLoader.mappingVersion());
        assertTrue(policyJarLoader.registeredCapabilities().contains("ui:menu:issuance:direct"));
    }

    @Test
    @DisplayName("GET /api/v1/dev/personas returns all 20 mock personas")
    void listDevPersonas() throws Exception {
        mockMvc.perform(get("/api/v1/dev/personas"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(20)));
    }

    @Test
    @DisplayName("GET /api/v1/me/capabilities evaluates issuer_emea_baseline vs issuer_emea_elevated with Liquibase seed")
    void capabilitiesBaselineVsElevatedIssuer() throws Exception {
        mockMvc.perform(get("/api/v1/me/capabilities")
                        .header("X-User-LoginId", "issuer_emea_baseline")
                        .header("X-User-Location", "EMEA")
                        .header("X-App-Name", "IAS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mappingVersion", is("ias-phase1-v2.4.0")))
                .andExpect(jsonPath("$.mfe.dataGroups", hasSize(1)))
                .andExpect(jsonPath("$.decisions['ui:menu:dashboard'].allowed", is(true)))
                .andExpect(jsonPath("$.decisions['ui:menu:issuance:direct'].allowed", is(true)))
                .andExpect(jsonPath("$.decisions['ui:menu:corporate-actions'].allowed", is(false)))
                .andExpect(jsonPath("$.decisions['ui:menu:reconciliation'].allowed", is(false)))
                .andExpect(jsonPath("$.decisions['ui:action:issuance:view'].allowed", is(true)))
                .andExpect(jsonPath("$.decisions['ui:action:issuance:create'].allowed", is(false)));

        mockMvc.perform(get("/api/v1/me/capabilities")
                        .header("X-User-LoginId", "issuer_emea_elevated")
                        .header("X-User-Location", "EMEA")
                        .header("X-App-Name", "IAS"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mfe.dataGroups", hasSize(1)))
                .andExpect(jsonPath("$.decisions['ui:menu:issuance:direct'].allowed", is(true)))
                .andExpect(jsonPath("$.decisions['ui:action:issuance:create'].allowed", is(true)))
                .andExpect(jsonPath("$.decisions['ui:action:trade-settlement:check_l1'].allowed", is(true)))
                .andExpect(jsonPath("$.decisions['ui:feature:manual-trade'].allowed", is(false)));
    }

    @Test
    @DisplayName("GET /api/v1/me/capabilities evaluates dealer_emea Manual Trade and Placing Dealer restriction")
    void capabilitiesDealerEmea() throws Exception {
        mockMvc.perform(get("/api/v1/me/capabilities")
                        .header("X-User-LoginId", "dealer_emea"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mfe.dataGroups", hasSize(1)))
                .andExpect(jsonPath("$.decisions['ui:feature:manual-trade'].allowed", is(true)))
                .andExpect(jsonPath("$.decisions['ui:feature:placing-dealer-payment-restricted'].allowed", is(true)));
    }

    @Test
    @DisplayName("Spring Security AuthorizationManager returns RFC 9457 ProblemDetail 403 on denied capability")
    void authorizationManagerReturnsRfc9457ProblemDetail() throws Exception {
        // GIDA is isolated from business-processing modules (SOD-03) -> 403 on direct-issuance
        mockMvc.perform(post("/api/v1/protected/direct-issuance")
                        .header("X-User-LoginId", "mfe_admin_gida"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status", is(403)))
                .andExpect(jsonPath("$.capability", is("ui:menu:issuance:direct")))
                .andExpect(jsonPath("$.mappingVersion", is("ias-phase1-v2.4.0")))
                .andExpect(jsonPath("$.missing", notNullValue()));

        // ISSUER is denied Manual Trade (strictly Role: DEALER)
        mockMvc.perform(post("/api/v1/protected/manual-trade")
                        .header("X-User-LoginId", "issuer_emea_baseline"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status", is(403)))
                .andExpect(jsonPath("$.capability", is("ui:feature:manual-trade")));

        // IT_SUPPORT_RO can view MFE_Admin but is denied Admin write action
        mockMvc.perform(post("/api/v1/protected/admin-action")
                        .header("X-User-LoginId", "it_support_ro"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.capability", is("ui:action:admin:admin")))
                .andExpect(jsonPath("$.mappingVersion", is("ias-phase1-v2.4.0")));

        // Elevated issuer succeeds on direct-issuance; dealer succeeds on manual-trade
        mockMvc.perform(post("/api/v1/protected/direct-issuance")
                        .header("X-User-LoginId", "issuer_emea_elevated"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ALLOWED")));

        mockMvc.perform(post("/api/v1/protected/manual-trade")
                        .header("X-User-LoginId", "dealer_emea"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("ALLOWED")));
    }

    @Test
    @DisplayName("POST /api/v1/policy/evaluate-4eyes enforces SOD-01/SOD-02, allows SYSTEM_EPIM, and writes audit log")
    void runtimeFourEyesAndAuditLog() throws Exception {
        // 1. Self-approval denied for ops_supervisor on PAY-2026-0002 (maker_id = ops_supervisor)
        mockMvc.perform(post("/api/v1/policy/evaluate-4eyes")
                        .header("X-User-LoginId", "ops_supervisor")
                        .header("X-On-Behalf-Of-Firm", "Global_Issuer_PLC")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recordId": "PAY-2026-0002",
                                  "module": "Payments",
                                  "action": "Check_L1"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.rule", is("SOD-01/SOD-02")))
                .andExpect(jsonPath("$.reason", containsString("Maker_ID == Checker_ID")));

        // 2. ops_supervisor approving ops_clerk's TRD-2026-0001 succeeds and logs on_behalf_of_firm
        mockMvc.perform(post("/api/v1/policy/evaluate-4eyes")
                        .header("X-User-LoginId", "ops_supervisor")
                        .header("X-On-Behalf-Of-Firm", "Global_Issuer_PLC")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recordId": "TRD-2026-0001",
                                  "module": "Trade_Settlement_Mgmt",
                                  "action": "Check_L1"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed", is(true)))
                .andExpect(jsonPath("$.onBehalfOfFirm", is("Global_Issuer_PLC")));

        // 3. Human Check_L1 allowed on SYSTEM_EPIM record TRD-EPIM-9001
        mockMvc.perform(post("/api/v1/policy/evaluate-4eyes")
                        .header("X-User-LoginId", "issuer_emea_elevated")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "recordId": "TRD-EPIM-9001",
                                  "module": "Trade_Settlement_Mgmt",
                                  "action": "Check_L1"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed", is(true)))
                .andExpect(jsonPath("$.makerId", is("SYSTEM_EPIM")))
                .andExpect(jsonPath("$.reason", containsString("SYSTEM_EPIM")));

        // Verify immutable audit log entries were persisted
        Integer auditCount = jdbcClient.sql("SELECT COUNT(*) FROM entitlement_audit_log WHERE on_behalf_of_firm = 'Global_Issuer_PLC'")
                .query(Integer.class)
                .single();
        assertTrue(auditCount >= 2, "Expected at least 2 audit rows with on_behalf_of_firm=Global_Issuer_PLC");
    }
}
