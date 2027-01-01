package com.ias.entitlement.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;

@Entity
@Table(name = "entitlement_audit_log")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
public class AuditLogEntity extends AbstractPersistableEntity<String> {

    @Id
    @Column(name = "id", length = 64, nullable = false)
    private String id;

    @Column(name = "actor_id", length = 64, nullable = false)
    private String actorId;

    @Column(name = "on_behalf_of_firm", length = 128)
    private String onBehalfOfFirm;

    @Column(name = "action", length = 32, nullable = false)
    private String action;

    @Column(name = "module", length = 64, nullable = false)
    private String module;

    @Column(name = "record_id", length = 64, nullable = false)
    private String recordId;

    @JdbcTypeCode(SqlTypes.TIMESTAMP)
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Convert(converter = MapJsonConverter.class)
    @JdbcTypeCode(SqlTypes.CLOB)
    @Column(name = "details_json")
    private Map<String, Object> details;
}
