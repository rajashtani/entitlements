package com.ias.entitlement.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "workflows")
public class WorkflowEntity {

    @Id
    @Column(name = "workflow_id", length = 64, nullable = false)
    private String workflowId;

    @Column(name = "code", length = 64, nullable = false, unique = true)
    private String code;

    @Column(name = "name", length = 128, nullable = false)
    private String name;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    protected WorkflowEntity() {
    }

    public String getWorkflowId() {
        return workflowId;
    }

    public String getCode() {
        return code;
    }

    public String getName() {
        return name;
    }

    public boolean isActive() {
        return active;
    }
}
