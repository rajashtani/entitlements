package com.ias.entitlement.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "workflow_four_eyes_state")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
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
}
