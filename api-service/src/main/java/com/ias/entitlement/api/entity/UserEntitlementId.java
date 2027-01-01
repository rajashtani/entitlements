package com.ias.entitlement.api.entity;

import java.io.Serializable;

public record UserEntitlementId(String userId, String entitlementId) implements Serializable {
}
