package com.ias.entitlement.api.repository;

import com.ias.entitlement.api.entity.FirmEntitlementEntity;
import com.ias.entitlement.api.entity.FirmEntitlementId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface FirmEntitlementRepository extends JpaRepository<FirmEntitlementEntity, FirmEntitlementId> {

    record FirmEntitlementSummary(
            String entitlementId,
            String code,
            boolean active,
            String status,
            String makerId
    ) {
    }

    @Query("""
            SELECT new com.ias.entitlement.api.repository.FirmEntitlementRepository$FirmEntitlementSummary(
                fe.entitlementId, ed.code, fe.active, fe.status, fe.makerId
            )
            FROM FirmEntitlementEntity fe
            JOIN fe.definition ed
            WHERE fe.firmId = :firmId
            ORDER BY ed.code ASC
            """)
    List<FirmEntitlementSummary> findSummariesByFirmId(@Param("firmId") String firmId);

    @Query("""
            SELECT ed.code FROM FirmEntitlementEntity fe
            JOIN fe.definition ed
            WHERE fe.firmId = :firmId
              AND ((fe.status = 'ACTIVE' AND fe.active = true)
                   OR (fe.status = 'PENDING_APPROVAL' AND fe.active = false))
            ORDER BY ed.code ASC
            """)
    List<String> findEffectiveEntitlementCodes(@Param("firmId") String firmId);

    @Query("""
            SELECT DISTINCT fe.firmId FROM FirmEntitlementEntity fe
            WHERE fe.status = 'PENDING_APPROVAL'
            ORDER BY fe.firmId ASC
            """)
    List<String> findDistinctFirmIdsByPendingApproval();

    Optional<FirmEntitlementEntity> findFirstByFirmIdAndStatus(String firmId, String status);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM FirmEntitlementEntity fe WHERE fe.firmId = :firmId AND fe.entitlementId = :entitlementId")
    int deleteByFirmIdAndEntitlementId(@Param("firmId") String firmId, @Param("entitlementId") String entitlementId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE FirmEntitlementEntity fe
            SET fe.active = :active,
                fe.status = :status,
                fe.makerId = :makerId,
                fe.checkerId = :checkerId
            WHERE fe.firmId = :firmId AND fe.entitlementId = :entitlementId
            """)
    int updateState(
            @Param("firmId") String firmId,
            @Param("entitlementId") String entitlementId,
            @Param("active") boolean active,
            @Param("status") String status,
            @Param("makerId") String makerId,
            @Param("checkerId") String checkerId
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE FirmEntitlementEntity fe
            SET fe.active = true, fe.status = 'ACTIVE'
            WHERE fe.firmId = :firmId AND fe.entitlementId = :entitlementId
            """)
    int restoreActiveById(@Param("firmId") String firmId, @Param("entitlementId") String entitlementId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            DELETE FROM FirmEntitlementEntity fe
            WHERE fe.firmId = :firmId
              AND fe.status = 'PENDING_APPROVAL'
              AND fe.active = :active
            """)
    int deletePendingByFirmIdAndActive(@Param("firmId") String firmId, @Param("active") boolean active);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE FirmEntitlementEntity fe
            SET fe.status = 'ACTIVE', fe.checkerId = :checkerId
            WHERE fe.firmId = :firmId
              AND fe.status = 'PENDING_APPROVAL'
              AND fe.active = true
            """)
    int promotePendingAdditions(@Param("firmId") String firmId, @Param("checkerId") String checkerId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE FirmEntitlementEntity fe
            SET fe.active = true, fe.status = 'ACTIVE'
            WHERE fe.firmId = :firmId
              AND fe.status = 'PENDING_APPROVAL'
              AND fe.active = false
            """)
    int restorePendingRemovals(@Param("firmId") String firmId);
}
