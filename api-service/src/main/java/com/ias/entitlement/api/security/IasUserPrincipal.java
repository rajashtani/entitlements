package com.ias.entitlement.api.security;

import com.ias.entitlement.contract.EemsPayload;
import com.ias.entitlement.contract.MfeContext;
import com.ias.entitlement.contract.UserProfile;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Authenticated principal held in Spring SecurityContext carrying resolved profile,
 * coarse-grained EEMS payload, fine-grained MFE context, and fail-closed portal disablement state.
 */
public record IasUserPrincipal(
        UserProfile profile,
        EemsPayload eems,
        MfeContext mfe,
        boolean disabled
) {
    public IasUserPrincipal(UserProfile profile, EemsPayload eems, MfeContext mfe) {
        this(profile, eems, mfe, false);
    }

    public String loginId() {
        return profile.loginId();
    }

    public String role() {
        Object val = eems.headers().get("Role");
        return val == null ? null : val.toString();
    }

    public String normalizedRole() {
        String r = role();
        return r == null ? "" : r.toUpperCase(Locale.ROOT);
    }

    public boolean hasRole(String... roles) {
        String current = role();
        return current != null && Arrays.stream(roles).anyMatch(current::equalsIgnoreCase);
    }

    public String userType() {
        Object val = eems.headers().get("UserType");
        return val == null ? null : val.toString();
    }

    public String externalFirm() {
        Object val = eems.headers().get("ExternalFirm");
        return val == null ? null : val.toString();
    }

    public String region() {
        Object val = eems.headers().get("Region");
        return val == null ? profile.location() : val.toString();
    }

    public List<String> groups() {
        Object val = eems.headers().get("Groups");
        if (val instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        return List.of();
    }
}
