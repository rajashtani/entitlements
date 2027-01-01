package com.ias.entitlement.api.entity;

import java.io.Serializable;
import java.util.Objects;

public class UserEntitlementId implements Serializable {

    private String userId;
    private String entitlementId;

    public UserEntitlementId() {
    }

    public UserEntitlementId(String userId, String entitlementId) {
        this.userId = userId;
        this.entitlementId = entitlementId;
    }

    public String getUserId() {
        return userId;
    }

    public String getEntitlementId() {
        return entitlementId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof UserEntitlementId that)) return false;
        return Objects.equals(userId, that.userId) && Objects.equals(entitlementId, that.entitlementId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(userId, entitlementId);
    }
}
