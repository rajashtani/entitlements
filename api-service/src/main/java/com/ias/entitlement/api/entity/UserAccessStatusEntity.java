package com.ias.entitlement.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Entity
@Table(name = "mfe_user_access_status")
public class UserAccessStatusEntity {

    @Id
    @Column(name = "user_id", length = 64, nullable = false)
    private String userId;

    @Column(name = "external_firm", length = 128, nullable = false)
    private String externalFirm;

    @Column(name = "is_disabled", nullable = false)
    private boolean disabled;

    @Column(name = "disabled_by", length = 64)
    private String disabledBy;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "disabled_at")
    private Instant disabledAt;

    protected UserAccessStatusEntity() {
    }

    public UserAccessStatusEntity(
            String userId,
            String externalFirm,
            boolean disabled,
            String disabledBy,
            Instant disabledAt
    ) {
        this.userId = userId;
        this.externalFirm = externalFirm;
        this.disabled = disabled;
        this.disabledBy = disabledBy;
        this.disabledAt = disabledAt;
    }

    public String getUserId() {
        return userId;
    }

    public String getExternalFirm() {
        return externalFirm;
    }

    public boolean isDisabled() {
        return disabled;
    }

    public void setDisabled(boolean disabled) {
        this.disabled = disabled;
    }

    public String getDisabledBy() {
        return disabledBy;
    }

    public void setDisabledBy(String disabledBy) {
        this.disabledBy = disabledBy;
    }

    public Instant getDisabledAt() {
        return disabledAt;
    }

    public void setDisabledAt(Instant disabledAt) {
        this.disabledAt = disabledAt;
    }
}
