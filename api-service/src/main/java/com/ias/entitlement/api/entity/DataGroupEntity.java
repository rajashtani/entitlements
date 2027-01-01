package com.ias.entitlement.api.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.BatchSize;

import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "mfe_data_groups")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class DataGroupEntity extends AbstractPersistableEntity<String> {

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

    @Setter
    @Column(name = "name", length = 128, nullable = false)
    private String name;

    @Setter
    @Column(name = "data_scope", length = 32, nullable = false)
    private String dataScope;

    @Setter
    @Column(name = "is_reusable", nullable = false)
    private boolean reusable;

    @Setter
    @Column(name = "target_firm_id", length = 128)
    private String targetFirmId;

    @Setter
    @Column(name = "status", length = 32, nullable = false)
    private String status;

    @Setter
    @Column(name = "is_active", nullable = false)
    private boolean active;

    @Setter
    @Column(name = "maker_id", length = 64, nullable = false)
    private String makerId;

    @Setter
    @Column(name = "checker_id", length = 64)
    private String checkerId;

    @Builder.Default
    @OneToMany(mappedBy = "dataGroup", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("staticDataType ASC, staticDataId ASC")
    @BatchSize(size = 50)
    private List<DataGroupItemEntity> items = new ArrayList<>();

    public void addItem(String itemId, String staticDataType, String staticDataId) {
        this.items.add(new DataGroupItemEntity(itemId, this, staticDataType, staticDataId));
    }

    public void clearItems() {
        this.items.clear();
    }
}
