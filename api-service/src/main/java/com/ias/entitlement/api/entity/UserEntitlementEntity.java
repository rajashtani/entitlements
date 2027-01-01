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
@Table(name = "user_entitlements")
@IdClass(UserEntitlementId.class)
public class UserEntitlementEntity {

    @Id
    @Column(name = "user_id", length = 64, nullable = false)
    private String userId;

    @Column(name = "firm_id", length = 128)
    private String firmId;

    @Id
    @Column(name = "entitlement_id", length = 64, nullable = false)
    private String entitlementId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "entitlement_id", nullable = false, insertable = false, updatable = false)
    private EntitlementDefinitionEntity definition;

    @Column(name = "status", length = 32, nullable = false)
    private String status;

    @Column(name = "maker_id", length = 64, nullable = false)
    private String makerId;

    @Column(name = "checker_id", length = 64)
    private String checkerId;

    protected UserEntitlementEntity() {
    }

    public UserEntitlementEntity(
            String userId,
            String firmId,
            String entitlementId,
            String status,
            String makerId,
            String checkerId
    ) {
        this.userId = userId;
        this.firmId = firmId;
        this.entitlementId = entitlementId;
        this.status = status;
        this.makerId = makerId;
        this.checkerId = checkerId;
    }

    public String getUserId() {
        return userId;
    }

    public String getFirmId() {
        return firmId;
    }

    public void setFirmId(String firmId) {
        this.firmId = firmId;
    }

    public String getEntitlementId() {
        return entitlementId;
    }

    public EntitlementDefinitionEntity getDefinition() {
        return definition;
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
