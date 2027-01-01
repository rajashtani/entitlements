package com.ias.entitlement.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "firm_entitlements")
@IdClass(FirmEntitlementId.class)
public class FirmEntitlementEntity {

    @Id
    @Column(name = "firm_id", length = 128, nullable = false)
    private String firmId;

    @Id
    @Column(name = "entitlement_id", length = 64, nullable = false)
    private String entitlementId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "entitlement_id", nullable = false, insertable = false, updatable = false)
    private EntitlementDefinitionEntity definition;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    @Column(name = "status", length = 32, nullable = false)
    private String status;

    @Column(name = "maker_id", length = 64, nullable = false)
    private String makerId;

    @Column(name = "checker_id", length = 64)
    private String checkerId;

    protected FirmEntitlementEntity() {
    }

    public FirmEntitlementEntity(
            String firmId,
            String entitlementId,
            boolean active,
            String status,
            String makerId,
            String checkerId
    ) {
        this.firmId = firmId;
        this.entitlementId = entitlementId;
        this.active = active;
        this.status = status;
        this.makerId = makerId;
        this.checkerId = checkerId;
    }

    public String getFirmId() {
        return firmId;
    }

    public String getEntitlementId() {
        return entitlementId;
    }

    public EntitlementDefinitionEntity getDefinition() {
        return definition;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getMakerId() {
        return makerId;
    }

    public void setMakerId(String makerId) {
        this.makerId = makerId;
    }

    public String getCheckerId() {
        return checkerId;
    }

    public void setCheckerId(String checkerId) {
        this.checkerId = checkerId;
    }
}
