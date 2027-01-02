package com.ias.entitlement.api.repository;

import com.ias.entitlement.api.entity.DataGroupAssignmentEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface DataGroupAssignmentRepository extends JpaRepository<DataGroupAssignmentEntity, String> {

    record AssignmentSummary(
            String id,
            String targetType,
            String userId,
            String externalFirm,
            String dataGroupId,
            String dataGroupName,
            List<String> subsetItemIds,
            String assignedByRole,
            String status,
            String makerId,
            String checkerId
    ) {
    }

    @Query("""
            SELECT DISTINCT g.id
            FROM DataGroupAssignmentEntity a
            JOIN a.dataGroup g
            WHERE a.targetType = 'USER'
              AND a.userId = :userId
              AND a.status = 'ACTIVE'
              AND g.status = 'ACTIVE'
              AND g.active = true
            ORDER BY g.id ASC
            """)
    List<String> findActiveUserAssignedGroupIds(@Param("userId") String userId);

    @Query("""
            SELECT DISTINCT new com.ias.entitlement.api.repository.DataGroupRepository$DataGroupSummary(
                g.id, g.groupCode, g.version, g.parentGroupId, g.name,
                g.dataScope, g.reusable, g.targetFirmId,
                g.status, g.active, g.makerId, g.checkerId
            )
            FROM DataGroupAssignmentEntity a
            JOIN a.dataGroup g
            WHERE a.targetType = 'FIRM'
              AND a.externalFirm = :firmId
              AND a.status = 'ACTIVE'
              AND g.status = 'ACTIVE'
              AND g.active = true
            ORDER BY g.name ASC
            """)
    List<DataGroupRepository.DataGroupSummary> findFirmAssignedGroupSummaries(@Param("firmId") String firmId);

    @Query("""
            SELECT new com.ias.entitlement.api.repository.DataGroupAssignmentRepository$AssignmentSummary(
                a.id, a.targetType, a.userId, a.externalFirm, a.dataGroupId,
                g.name, a.subsetItemIds, a.assignedByRole,
                a.status, a.makerId, a.checkerId
            )
            FROM DataGroupAssignmentEntity a
            JOIN a.dataGroup g
            WHERE g.active = true
              AND (:firmId IS NULL OR LOWER(a.externalFirm) = LOWER(:firmId))
              AND (:userId IS NULL OR LOWER(a.userId) = LOWER(:userId))
            ORDER BY a.targetType ASC, a.externalFirm ASC, a.userId ASC, a.id ASC
            """)
    List<AssignmentSummary> findActiveGroupAssignmentSummaries(
            @Param("firmId") String firmId,
            @Param("userId") String userId
    );

    @Query("""
            SELECT new com.ias.entitlement.api.repository.DataGroupAssignmentRepository$AssignmentSummary(
                a.id, a.targetType, a.userId, a.externalFirm, a.dataGroupId,
                g.name, a.subsetItemIds, a.assignedByRole,
                a.status, a.makerId, a.checkerId
            )
            FROM DataGroupAssignmentEntity a
            JOIN a.dataGroup g
            WHERE a.status = 'PENDING_APPROVAL'
            ORDER BY a.id ASC
            """)
    List<AssignmentSummary> findPendingAssignmentSummaries();

    @Query("""
            SELECT new com.ias.entitlement.api.repository.DataGroupAssignmentRepository$AssignmentSummary(
                a.id, a.targetType, a.userId, a.externalFirm, a.dataGroupId,
                g.name, a.subsetItemIds, a.assignedByRole,
                a.status, a.makerId, a.checkerId
            )
            FROM DataGroupAssignmentEntity a
            JOIN a.dataGroup g
            WHERE a.id = :id AND a.status = 'PENDING_APPROVAL'
            """)
    Optional<AssignmentSummary> findPendingSummaryById(@Param("id") String id);

    boolean existsByTargetTypeAndExternalFirmAndDataGroupIdAndStatus(
            String targetType,
            String externalFirm,
            String dataGroupId,
            String status
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            DELETE FROM DataGroupAssignmentEntity a
            WHERE a.targetType = :targetType
              AND a.userId = :userId
              AND a.dataGroupId = :dataGroupId
            """)
    int deleteByTargetTypeAndUserIdAndDataGroupId(
            @Param("targetType") String targetType,
            @Param("userId") String userId,
            @Param("dataGroupId") String dataGroupId
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE DataGroupAssignmentEntity a SET a.dataGroupId = :newGroupId WHERE a.dataGroupId = :oldGroupId")
    int migrateAssignmentsToNewVersion(@Param("oldGroupId") String oldGroupId, @Param("newGroupId") String newGroupId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            DELETE FROM DataGroupAssignmentEntity a
            WHERE a.id <> :id
              AND a.status = 'ACTIVE'
              AND EXISTS (
                  SELECT 1
                  FROM DataGroupAssignmentEntity src
                  WHERE src.id = :id
                    AND src.targetType = a.targetType
                    AND COALESCE(src.userId, '__NONE__') = COALESCE(a.userId, '__NONE__')
                    AND COALESCE(src.externalFirm, '__NONE__') = COALESCE(a.externalFirm, '__NONE__')
                    AND src.dataGroupId = a.dataGroupId
              )
            """)
    int deleteDuplicateActiveAssignmentsForPending(@Param("id") String pendingId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE DataGroupAssignmentEntity a SET a.status = 'ACTIVE', a.checkerId = :checkerId WHERE a.id = :id")
    int promoteAssignment(@Param("id") String id, @Param("checkerId") String checkerId);

    @Query("""
            SELECT new com.ias.entitlement.api.repository.DataGroupAssignmentRepository$AssignmentSummary(
                a.id, a.targetType, a.userId, a.externalFirm, a.dataGroupId,
                g.name, a.subsetItemIds, a.assignedByRole,
                a.status, a.makerId, a.checkerId
            )
            FROM DataGroupAssignmentEntity a
            JOIN a.dataGroup g
            WHERE a.targetType = 'USER'
              AND LOWER(a.userId) = LOWER(:userId)
              AND a.dataGroupId = :dataGroupId
              AND a.status IN ('ACTIVE', 'PENDING_APPROVAL')
            ORDER BY a.status ASC, a.id ASC
            """)
    List<AssignmentSummary> findUserGroupAssignments(
            @Param("userId") String userId,
            @Param("dataGroupId") String dataGroupId
    );

    @Query("""
            SELECT new com.ias.entitlement.api.repository.DataGroupAssignmentRepository$AssignmentSummary(
                a.id, a.targetType, a.userId, a.externalFirm, a.dataGroupId,
                g.name, a.subsetItemIds, a.assignedByRole,
                a.status, a.makerId, a.checkerId
            )
            FROM DataGroupAssignmentEntity a
            JOIN a.dataGroup g
            WHERE a.targetType = 'USER'
              AND LOWER(a.userId) = LOWER(:userId)
              AND a.assignedByRole = 'MFE_ADMIN_EXT'
              AND a.status = 'PENDING_APPROVAL'
            ORDER BY a.id ASC
            """)
    List<AssignmentSummary> findPendingExtUserAssignments(@Param("userId") String userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            DELETE FROM DataGroupAssignmentEntity a
            WHERE a.targetType = :targetType
              AND LOWER(a.userId) = LOWER(:userId)
              AND a.dataGroupId = :dataGroupId
              AND a.status = :status
            """)
    int deleteByTargetTypeAndUserIdAndDataGroupIdAndStatus(
            @Param("targetType") String targetType,
            @Param("userId") String userId,
            @Param("dataGroupId") String dataGroupId,
            @Param("status") String status
    );

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE DataGroupAssignmentEntity a
            SET a.makerId = :makerId
            WHERE a.targetType = 'USER'
              AND LOWER(a.userId) = LOWER(:userId)
              AND a.assignedByRole = 'MFE_ADMIN_EXT'
              AND a.status = 'PENDING_APPROVAL'
            """)
    int updatePendingExtUserMakerId(@Param("userId") String userId, @Param("makerId") String makerId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            DELETE FROM DataGroupAssignmentEntity a
            WHERE a.targetType = 'USER'
              AND LOWER(a.userId) = LOWER(:userId)
              AND a.assignedByRole = 'MFE_ADMIN_EXT'
              AND a.status = 'PENDING_APPROVAL'
            """)
    int deletePendingExtUserAssignments(@Param("userId") String userId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM DataGroupAssignmentEntity a WHERE a.id = :id AND a.status = 'PENDING_APPROVAL'")
    int deletePendingById(@Param("id") String id);
}
