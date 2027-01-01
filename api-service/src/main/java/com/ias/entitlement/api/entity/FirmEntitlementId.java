package com.ias.entitlement.api.entity;

import java.io.Serializable;

public record FirmEntitlementId(String firmId, String entitlementId) implements Serializable {
}
