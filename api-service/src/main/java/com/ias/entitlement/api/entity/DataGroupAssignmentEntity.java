package com.ias.entitlement.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

@Entity
@Table(name = "mfe_user_data_group_assignments")
public class DataGroupAssignmentEntity implements Persistable<String> {

    @Id
    @Column(name = "id", length = 64, nullable = false)
    private String id;

    @Column(name = "target_type", length = 16, nullable = false)
    private String targetType;

    @Column(name = "user_id", length = 64)
    private String userId;

    @Column(name = "external_firm", length = 128)
    private String externalFirm;

    @Column(name = "data_group_id", length = 64, nullable = false)
    private String dataGroupId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "data_group_id", nullable = false, insertable = false, updatable = false)
    private DataGroupEntity dataGroup;

    @Column(name = "subset_item_ids_json", length = 4000)
    private String subsetItemIdsJson;

    @Column(name = "assigned_by_role", length = 32, nullable = false)
    private String assignedByRole;

    @Column(name = "status", length = 32, nullable = false)
    private String status;

    @Column(name = "maker_id", length = 64, nullable = false)
    private String makerId;

    @Column(name = "checker_id", length = 64)
    private String checkerId;

    @Transient
    private boolean isNew = true;

    protected DataGroupAssignmentEntity() {
    }

    public DataGroupAssignmentEntity(
            String id,
            String targetType,
            String userId,
            String externalFirm,
            String dataGroupId,
            String subsetItemIdsJson,
            String assignedByRole,
            String status,
            String makerId,
            String checkerId
    ) {
        this.id = id;
        this.targetType = targetType;
        this.userId = userId;
        this.externalFirm = externalFirm;
        this.dataGroupId = dataGroupId;
        this.subsetItemIdsJson = subsetItemIdsJson;
        this.assignedByRole = assignedByRole;
        this.status = status;
        this.makerId = makerId;
        this.checkerId = checkerId;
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

    public String getTargetType() {
        return targetType;
    }

    public String getUserId() {
        return userId;
    }

    public String getExternalFirm() {
        return externalFirm;
    }

    public String getDataGroupId() {
        return dataGroupId;
    }

    public void setDataGroupId(String dataGroupId) {
        this.dataGroupId = dataGroupId;
    }

    public DataGroupEntity getDataGroup() {
        return dataGroup;
    }

    public String getSubsetItemIdsJson() {
        return subsetItemIdsJson;
    }

    public String getAssignedByRole() {
        return assignedByRole;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getMakerId() {
        return makerId;
    }

    public String getCheckerId() {
        return checkerId;
    }

    public void setCheckerId(String checkerId) {
        this.checkerId = checkerId;
    }
}
