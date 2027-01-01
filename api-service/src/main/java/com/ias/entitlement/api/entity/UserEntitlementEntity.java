package com.ias.entitlement.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "user_entitlements")
@IdClass(UserEntitlementId.class)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class UserEntitlementEntity {

    @Id
    @Column(name = "user_id", length = 64, nullable = false)
    private String userId;

    @Setter
    @Column(name = "firm_id", length = 128)
    private String firmId;

    @Id
    @Column(name = "entitlement_id", length = 64, nullable = false)
    private String entitlementId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "entitlement_id", nullable = false, insertable = false, updatable = false)
    private EntitlementDefinitionEntity definition;

    @Setter
    @Column(name = "status", length = 32, nullable = false)
    private String status;

    @Setter
    @Column(name = "maker_id", length = 64, nullable = false)
    private String makerId;

    @Setter
    @Column(name = "checker_id", length = 64)
    private String checkerId;
}
