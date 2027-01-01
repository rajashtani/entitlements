package com.ias.entitlement.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Entity
@Table(name = "firm_settings")
public class FirmSettingsEntity {

    @Id
    @Column(name = "firm_id", length = 128, nullable = false)
    private String firmId;

    @Column(name = "firm_name", length = 256, nullable = false)
    private String firmName;

    @Column(name = "region", length = 16, nullable = false)
    private String region;

    @Column(name = "legal_entity_code", length = 64)
    private String legalEntityCode;

    @Column(name = "eems_group", length = 64, nullable = false)
    private String eemsGroup;

    @Column(name = "maker_checker_enabled", nullable = false)
    private boolean makerCheckerEnabled;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    @Column(name = "updated_by", length = 64, nullable = false)
    private String updatedBy;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected FirmSettingsEntity() {
    }

    public String getFirmId() {
        return firmId;
    }

    public String getFirmName() {
        return firmName;
    }

    public String getRegion() {
        return region;
    }

    public String getLegalEntityCode() {
        return legalEntityCode;
    }

    public String getEemsGroup() {
        return eemsGroup;
    }

    public boolean isMakerCheckerEnabled() {
        return makerCheckerEnabled;
    }

    public void setMakerCheckerEnabled(boolean makerCheckerEnabled) {
        this.makerCheckerEnabled = makerCheckerEnabled;
    }

    public boolean isActive() {
        return active;
    }

    public String getUpdatedBy() {
        return updatedBy;
    }

    public void setUpdatedBy(String updatedBy) {
        this.updatedBy = updatedBy;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
