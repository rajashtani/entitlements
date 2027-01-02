package com.ias.entitlement.api.repository;

import com.ias.entitlement.api.entity.UserEntitlementEntity;
import com.ias.entitlement.api.entity.UserEntitlementId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface UserEntitlementRepository extends JpaRepository<UserEntitlementEntity, UserEntitlementId> {

    record UserEntitlementSummary(
            String userId,
            String entitlementId,
            String firmId,
            String code,
            String status,
            String makerId
    ) {
    }

    record WorkflowCapabilitySummary(
            String moduleCode,
            String capabilityCode
    ) {
    }

    @Query("""
            SELECT new com.ias.entitlement.api.repository.UserEntitlementRepository$UserEntitlementSummary(
                ue.userId, ue.entitlementId, ue.firmId, ed.code, ue.status, ue.makerId
            )
            FROM UserEntitlementEntity ue
            JOIN ue.definition ed
            WHERE ue.userId = :userId
            ORDER BY ed.code ASC
            """)
    List<UserEntitlementSummary> findSummariesByUserId(@Param("userId") String userId);

    @Query("""
            SELECT new com.ias.entitlement.api.repository.UserEntitlementRepository$UserEntitlementSummary(
                ue.userId, ue.entitlementId, ue.firmId, ed.code, ue.status, ue.makerId
            )
            FROM UserEntitlementEntity ue
            JOIN ue.definition ed
            WHERE ue.userId IN :userIds
            ORDER BY ue.userId ASC, ed.code ASC
            """)
    List<UserEntitlementSummary> findSummariesByUserIdIn(@Param("userIds") Collection<String> userIds);

    @Query("""
            SELECT new com.ias.entitlement.api.repository.UserEntitlementRepository$WorkflowCapabilitySummary(
                w.code, ed.code
            )
            FROM UserEntitlementEntity ue
            JOIN ue.definition ed
            JOIN ed.workflow w
            WHERE ue.userId = :userId
              AND ue.status IN ('ACTIVE', 'PENDING_REVOKE')
              AND ed.active = true
              AND w.active = true
            ORDER BY w.code ASC, ed.code ASC
            """)
    List<WorkflowCapabilitySummary> findEffectiveCapabilitiesByUserId(@Param("userId") String userId);

    @Query("""
            SELECT DISTINCT ue.userId FROM UserEntitlementEntity ue
            WHERE ue.status IN ('PENDING_APPROVAL', 'PENDING_REVOKE')
            ORDER BY ue.userId ASC
            """)
    List<String> findDistinctPendingUserIds();

    Optional<UserEntitlementEntity> findFirstByUserIdAndStatusIn(String userId, Collection<String> statuses);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM UserEntitlementEntity ue WHERE ue.userId = :userId")
    int deleteAllByUserId(@Param("userId") String userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM UserEntitlementEntity ue WHERE ue.userId = :userId AND ue.entitlementId = :entitlementId")
    int deleteByUserIdAndEntitlementId(@Param("userId") String userId, @Param("entitlementId") String entitlementId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE UserEntitlementEntity ue
            SET ue.status = 'PENDING_REVOKE',
                ue.makerId = :makerId,
                ue.checkerId = NULL
            WHERE ue.userId = :userId AND ue.entitlementId = :entitlementId
            """)
    int stagePendingRevoke(
            @Param("userId") String userId,
            @Param("entitlementId") String entitlementId,
            @Param("makerId") String makerId
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE UserEntitlementEntity ue
            SET ue.status = :status
            WHERE ue.userId = :userId AND ue.entitlementId = :entitlementId
            """)
    int updateStatusById(
            @Param("userId") String userId,
            @Param("entitlementId") String entitlementId,
            @Param("status") String status
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM UserEntitlementEntity ue WHERE ue.userId = :userId AND ue.status = :status")
    int deleteByUserIdAndStatus(@Param("userId") String userId, @Param("status") String status);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE UserEntitlementEntity ue
            SET ue.status = 'ACTIVE', ue.checkerId = :checkerId
            WHERE ue.userId = :userId AND ue.status = 'PENDING_APPROVAL'
            """)
    int promotePendingAdditions(@Param("userId") String userId, @Param("checkerId") String checkerId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE UserEntitlementEntity ue
            SET ue.makerId = :makerId
            WHERE ue.userId = :userId AND ue.status IN ('PENDING_APPROVAL', 'PENDING_REVOKE')
            """)
    int updatePendingMakerId(@Param("userId") String userId, @Param("makerId") String makerId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE UserEntitlementEntity ue
            SET ue.status = 'ACTIVE'
            WHERE ue.userId = :userId AND ue.status = 'PENDING_REVOKE'
            """)
    int restorePendingRevocations(@Param("userId") String userId);
}
