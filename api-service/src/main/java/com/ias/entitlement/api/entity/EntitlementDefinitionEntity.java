package com.ias.entitlement.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "entitlement_definitions")
public class EntitlementDefinitionEntity {

    @Id
    @Column(name = "entitlement_id", length = 64, nullable = false)
    private String entitlementId;

    @Column(name = "workflow_id", length = 64, nullable = false)
    private String workflowId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "workflow_id", nullable = false, insertable = false, updatable = false)
    private WorkflowEntity workflow;

    @Column(name = "code", length = 128, nullable = false, unique = true)
    private String code;

    @Column(name = "description", length = 256, nullable = false)
    private String description;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    protected EntitlementDefinitionEntity() {
    }

    public String getEntitlementId() {
        return entitlementId;
    }

    public String getWorkflowId() {
        return workflowId;
    }

    public WorkflowEntity getWorkflow() {
        return workflow;
    }

    public String getCode() {
        return code;
    }

    public String getDescription() {
        return description;
    }

    public boolean isActive() {
        return active;
    }
}
