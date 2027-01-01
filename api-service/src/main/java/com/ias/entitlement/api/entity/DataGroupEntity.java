package com.ias.entitlement.api.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.hibernate.annotations.BatchSize;
import org.springframework.data.domain.Persistable;

import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "mfe_data_groups")
public class DataGroupEntity implements Persistable<String> {

    @Id
    @Column(name = "id", length = 64, nullable = false)
    private String id;

    @Column(name = "group_code", length = 64, nullable = false)
    private String groupCode;

    // Business version number (v1, v2 across distinct draft rows) — NOT an optimistic locking @Version
    @Column(name = "version", nullable = false)
    private int version;

    @Column(name = "parent_group_id", length = 64)
    private String parentGroupId;

    @Column(name = "name", length = 128, nullable = false)
    private String name;

    @Column(name = "data_scope", length = 32, nullable = false)
    private String dataScope;

    @Column(name = "is_reusable", nullable = false)
    private boolean reusable;

    @Column(name = "target_firm_id", length = 128)
    private String targetFirmId;

    @Column(name = "status", length = 32, nullable = false)
    private String status;

    @Column(name = "is_active", nullable = false)
    private boolean active;

    @Column(name = "maker_id", length = 64, nullable = false)
    private String makerId;

    @Column(name = "checker_id", length = 64)
    private String checkerId;

    @OneToMany(mappedBy = "dataGroup", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("staticDataType ASC, staticDataId ASC")
    @BatchSize(size = 50)
    private List<DataGroupItemEntity> items = new ArrayList<>();

    @Transient
    private boolean isNew = true;

    protected DataGroupEntity() {
    }

    public DataGroupEntity(
            String id,
            String groupCode,
            int version,
            String parentGroupId,
            String name,
            String dataScope,
            boolean reusable,
            String targetFirmId,
            String status,
            boolean active,
            String makerId,
            String checkerId
    ) {
        this.id = id;
        this.groupCode = groupCode;
        this.version = version;
        this.parentGroupId = parentGroupId;
        this.name = name;
        this.dataScope = dataScope;
        this.reusable = reusable;
        this.targetFirmId = targetFirmId;
        this.status = status;
        this.active = active;
        this.makerId = makerId;
        this.checkerId = checkerId;
    }

    public void addItem(String itemId, String staticDataType, String staticDataId) {
        this.items.add(new DataGroupItemEntity(itemId, this, staticDataType, staticDataId));
    }

    public void clearItems() {
        this.items.clear();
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

    public String getGroupCode() {
        return groupCode;
    }

    public int getVersion() {
        return version;
    }

    public String getParentGroupId() {
        return parentGroupId;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDataScope() {
        return dataScope;
    }

    public void setDataScope(String dataScope) {
        this.dataScope = dataScope;
    }

    public boolean isReusable() {
        return reusable;
    }

    public void setReusable(boolean reusable) {
        this.reusable = reusable;
    }

    public String getTargetFirmId() {
        return targetFirmId;
    }

    public void setTargetFirmId(String targetFirmId) {
        this.targetFirmId = targetFirmId;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    public String getMakerId() {
        return makerId;
    }

    public void setMakerId(String makerId) {
        this.makerId = makerId;
    }

    public String getCheckerId() {
        return checkerId;
    }

    public void setCheckerId(String checkerId) {
        this.checkerId = checkerId;
    }

    public List<DataGroupItemEntity> getItems() {
        return items;
    }
}
