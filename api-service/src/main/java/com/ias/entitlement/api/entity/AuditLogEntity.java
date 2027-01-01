package com.ias.entitlement.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

import java.time.Instant;

@Entity
@Table(name = "entitlement_audit_log")
public class AuditLogEntity implements Persistable<String> {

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

    @JdbcTypeCode(SqlTypes.CLOB)
    @Column(name = "details_json")
    private String detailsJson;

    @Transient
    private boolean isNew = true;

    protected AuditLogEntity() {
    }

    public AuditLogEntity(
            String id,
            String actorId,
            String onBehalfOfFirm,
            String action,
            String module,
            String recordId,
            Instant createdAt,
            String detailsJson
    ) {
        this.id = id;
        this.actorId = actorId;
        this.onBehalfOfFirm = onBehalfOfFirm;
        this.action = action;
        this.module = module;
        this.recordId = recordId;
        this.createdAt = createdAt;
        this.detailsJson = detailsJson;
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    @PostPersist
    @PostLoad
    void markNotNew() {
        this.isNew = false;
    }

    public String getActorId() {
        return actorId;
    }

    public String getOnBehalfOfFirm() {
        return onBehalfOfFirm;
    }

    public String getAction() {
        return action;
    }

    public String getModule() {
        return module;
    }

    public String getRecordId() {
        return recordId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public String getDetailsJson() {
        return detailsJson;
    }
}
