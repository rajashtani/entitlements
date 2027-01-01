package com.ias.entitlement.api.entity;

import java.io.Serializable;
import java.util.Objects;

public class FirmEntitlementId implements Serializable {

    private String firmId;
    private String entitlementId;

    public FirmEntitlementId() {
    }

    public FirmEntitlementId(String firmId, String entitlementId) {
        this.firmId = firmId;
        this.entitlementId = entitlementId;
    }

    public String getFirmId() {
        return firmId;
    }

    public String getEntitlementId() {
        return entitlementId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof FirmEntitlementId that)) return false;
        return Objects.equals(firmId, that.firmId) && Objects.equals(entitlementId, that.entitlementId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(firmId, entitlementId);
    }
}
