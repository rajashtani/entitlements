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
@Table(name = "mfe_data_group_items")
public class DataGroupItemEntity implements Persistable<String> {

    @Id
    @Column(name = "id", length = 64, nullable = false)
    private String id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "data_group_id", nullable = false)
    private DataGroupEntity dataGroup;

    @Column(name = "static_data_type", length = 32, nullable = false)
    private String staticDataType;

    @Column(name = "static_data_id", length = 64, nullable = false)
    private String staticDataId;

    @Transient
    private boolean isNew = true;

    protected DataGroupItemEntity() {
    }

    public DataGroupItemEntity(
            String id,
            DataGroupEntity dataGroup,
            String staticDataType,
            String staticDataId
    ) {
        this.id = id;
        this.dataGroup = dataGroup;
        this.staticDataType = staticDataType;
        this.staticDataId = staticDataId;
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

    public DataGroupEntity getDataGroup() {
        return dataGroup;
    }

    public String getStaticDataType() {
        return staticDataType;
    }

    public String getStaticDataId() {
        return staticDataId;
    }
}
