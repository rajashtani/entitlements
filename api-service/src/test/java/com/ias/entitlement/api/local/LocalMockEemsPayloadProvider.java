package com.ias.entitlement.api.local;

import com.ias.entitlement.api.eems.EemsPayloadProvider;
import com.ias.entitlement.contract.EemsPayload;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

/**
 * Local & test EEMS provider loading persona JSON fixtures from {@code classpath:eems-mocks/}.
 */
@Component
@ConditionalOnProperty(name = "ias.local-mocks.enabled", havingValue = "true")
public class LocalMockEemsPayloadProvider implements EemsPayloadProvider {

    public static final List<PersonaSummary> AVAILABLE_PERSONAS = List.of(
            new PersonaSummary("issuer_emea_baseline", "External ISSUER (Baseline View)", "External", "Global_Issuer_PLC", "ISSUER"),
            new PersonaSummary("issuer_emea_elevated", "External ISSUER (MFE Elevated + Direct Issuance)", "External", "Global_Issuer_PLC", "ISSUER"),
            new PersonaSummary("gi_treasury_analyst", "External ISSUER Analyst (Global_Issuer_PLC)", "External", "Global_Issuer_PLC", "ISSUER"),
            new PersonaSummary("dealer_emea", "External DEALER (Manual Trade + Placing Dealer)", "External", "Apex_Dealer_Bank", "DEALER"),
            new PersonaSummary("apex_syndicate_trader", "External DEALER Trader (Apex_Dealer_Bank)", "External", "Apex_Dealer_Bank", "DEALER"),
            new PersonaSummary("bondholder_small", "External BONDHOLDER (Direct Issuance)", "External", "Nordic_Income_Fund", "BONDHOLDER"),
            new PersonaSummary("issuer_nam_user", "External ISSUER NAM (Liberty_Capital_Corp)", "External", "Liberty_Capital_Corp", "ISSUER"),
            new PersonaSummary("ops_clerk", "Internal OPS Clerk (View/Create/Modify)", "Internal", "OPERATIONS", null),
            new PersonaSummary("ops_supervisor", "Internal OPS Supervisor (Check_L1/Delete/Export)", "Internal", "OPERATIONS", null),
            new PersonaSummary("ops_superuser", "Internal OPS Super User (Check_L2)", "Internal", "OPERATIONS", null),
            new PersonaSummary("ops_clerk_nam", "Internal OPS Clerk NAM (Baseline View — GIDA Assignable)", "Internal", "OPERATIONS", null),
            new PersonaSummary("mfe_admin_biz", "Internal Business MFE Admin — Maker (EMEA)", "Internal", "OPERATIONS", "MFE_ADMIN_BIZ"),
            new PersonaSummary("mfe_admin_biz_checker", "Internal Business MFE Admin — Checker (EMEA)", "Internal", "OPERATIONS", "MFE_ADMIN_BIZ"),
            new PersonaSummary("mfe_admin_biz_nam", "Internal Business MFE Admin — Maker (NAM)", "Internal", "OPERATIONS", "MFE_ADMIN_BIZ"),
            new PersonaSummary("mfe_admin_gida", "GIDA Entitlement Admin — Maker", "Internal", "GIDA", "MFE_ADMIN_GIDA"),
            new PersonaSummary("mfe_admin_gida_checker", "GIDA Entitlement Admin — Checker", "Internal", "GIDA", "MFE_ADMIN_GIDA"),
            new PersonaSummary("mfe_admin_ext", "External Firm MFE Admin — Maker (Global_Issuer_PLC, MC=ON)", "External", "Global_Issuer_PLC", "MFE_ADMIN_EXT"),
            new PersonaSummary("mfe_admin_ext_checker", "External Firm MFE Admin — Checker (Global_Issuer_PLC, MC=ON)", "External", "Global_Issuer_PLC", "MFE_ADMIN_EXT"),
            new PersonaSummary("mfe_admin_ext_apex", "External Firm MFE Admin (Apex_Dealer_Bank, MC=OFF)", "External", "Apex_Dealer_Bank", "MFE_ADMIN_EXT"),
            new PersonaSummary("it_support_ro", "IT Support (Read-Only View)", "Internal", "IT_SUPPORT", "IT_SUPPORT_RO")
    );

    private final ObjectMapper objectMapper;

    public LocalMockEemsPayloadProvider(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public EemsPayload fetch(String appName, String loginId) {
        if (loginId == null || loginId.isBlank()) {
            return EemsPayload.empty();
        }
        String sanitized = loginId.replaceAll("[^a-zA-Z0-9_\\-]", "");
        ClassPathResource resource = new ClassPathResource("eems-mocks/" + sanitized + ".json");
        if (!resource.exists()) {
            return EemsPayload.empty();
        }
        try (InputStream is = resource.getInputStream()) {
            Map<String, Object> raw = objectMapper.readValue(is, new TypeReference<>() {});
            @SuppressWarnings("unchecked")
            Map<String, Object> headers = (Map<String, Object>) raw.getOrDefault("headers", Map.of());
            @SuppressWarnings("unchecked")
            Map<String, List<String>> entitlements = (Map<String, List<String>>) raw.getOrDefault("entitlements", Map.of());
            return new EemsPayload(headers, entitlements);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to read mock EEMS fixture for loginId=" + loginId, ex);
        }
    }

    public List<PersonaSummary> listPersonas() {
        return AVAILABLE_PERSONAS;
    }

    public record PersonaSummary(
            String loginId,
            String label,
            String userType,
            String unitOrFirm,
            String role
    ) {
    }
}
