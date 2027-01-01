package com.ias.entitlement.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Entity
@Table(name = "firm_settings")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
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

    @Setter
    @Column(name = "maker_checker_enabled", nullable = false)
    private boolean makerCheckerEnabled;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    @Setter
    @Column(name = "updated_by", length = 64, nullable = false)
    private String updatedBy;

    @Setter
    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
