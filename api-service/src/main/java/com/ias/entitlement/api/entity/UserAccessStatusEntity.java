package com.ias.entitlement.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Entity
@Table(name = "mfe_user_access_status")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class UserAccessStatusEntity {

    @Id
    @Column(name = "user_id", length = 64, nullable = false)
    private String userId;

    @Column(name = "external_firm", length = 128, nullable = false)
    private String externalFirm;

    @Setter
    @Column(name = "is_disabled", nullable = false)
    private boolean disabled;

    @Setter
    @Column(name = "disabled_by", length = 64)
    private String disabledBy;

    @Setter
    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "disabled_at")
    private Instant disabledAt;
}
