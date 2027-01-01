package com.ias.entitlement.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Entity
@Table(name = "mfe_user_data_group_assignments")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class DataGroupAssignmentEntity extends AbstractPersistableEntity<String> {

    @Id
    @Column(name = "id", length = 64, nullable = false)
    private String id;

    @Column(name = "target_type", length = 16, nullable = false)
    private String targetType;

    @Column(name = "user_id", length = 64)
    private String userId;

    @Column(name = "external_firm", length = 128)
    private String externalFirm;

    @Setter
    @Column(name = "data_group_id", length = 64, nullable = false)
    private String dataGroupId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "data_group_id", nullable = false, insertable = false, updatable = false)
    private DataGroupEntity dataGroup;

    @Convert(converter = StringListJsonConverter.class)
    @Column(name = "subset_item_ids_json", length = 4000)
    private List<String> subsetItemIds;

    @Column(name = "assigned_by_role", length = 32, nullable = false)
    private String assignedByRole;

    @Setter
    @Column(name = "status", length = 32, nullable = false)
    private String status;

    @Column(name = "maker_id", length = 64, nullable = false)
    private String makerId;

    @Setter
    @Column(name = "checker_id", length = 64)
    private String checkerId;
}
