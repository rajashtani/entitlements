package com.ias.entitlement.contract;

import java.util.Objects;

/**
 * Evaluation input combining the target capability key with user profile, EEMS payload, and MFE context.
 */
public record CapabilityRequest(
        String capability,
        UserProfile profile,
        EemsPayload eems,
        MfeContext mfe
) {
    public CapabilityRequest {
        Objects.requireNonNull(capability, "capability must not be null");
        if (capability.isBlank()) {
            throw new IllegalArgumentException("capability must not be blank");
        }
        Objects.requireNonNull(profile, "profile must not be null");
        eems = eems == null ? EemsPayload.empty() : eems;
        mfe = mfe == null ? MfeContext.empty() : mfe;
    }
}
