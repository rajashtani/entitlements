package com.ias.entitlement.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "workflow_four_eyes_state")
public class WorkflowFourEyesStateEntity {

    @Id
    @Column(name = "record_id", length = 64, nullable = false)
    private String recordId;

    @Column(name = "module", length = 64, nullable = false)
    private String module;

    @Column(name = "maker_id", length = 64, nullable = false)
    private String makerId;

    @Column(name = "checker_l1_id", length = 64)
    private String checkerL1Id;

    @Column(name = "checker_l2_id", length = 64)
    private String checkerL2Id;

    @Column(name = "status", length = 32, nullable = false)
    private String status;

    protected WorkflowFourEyesStateEntity() {
    }

    public WorkflowFourEyesStateEntity(
            String recordId,
            String module,
            String makerId,
            String checkerL1Id,
            String checkerL2Id,
            String status
    ) {
        this.recordId = recordId;
        this.module = module;
        this.makerId = makerId;
        this.checkerL1Id = checkerL1Id;
        this.checkerL2Id = checkerL2Id;
        this.status = status;
    }

    public String getRecordId() {
        return recordId;
    }

    public String getModule() {
        return module;
    }

    public String getMakerId() {
        return makerId;
    }

    public String getCheckerL1Id() {
        return checkerL1Id;
    }

    public String getCheckerL2Id() {
        return checkerL2Id;
    }

    public String getStatus() {
        return status;
    }
}
