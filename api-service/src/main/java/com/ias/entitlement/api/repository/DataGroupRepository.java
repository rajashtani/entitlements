package com.ias.entitlement.api.repository;

import com.ias.entitlement.api.entity.DataGroupEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DataGroupRepository extends JpaRepository<DataGroupEntity, String> {

    record DataGroupSummary(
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
        public String normalizedDataScope() {
            return (dataScope == null || dataScope.isBlank()) ? "ALL" : dataScope;
        }

        public boolean isScopeLocked() {
            return !"PENDING_APPROVAL".equals(status) || parentGroupId != null;
        }
    }

    Optional<DataGroupSummary> findProjectedById(String id);

    List<DataGroupSummary> findByActiveTrueAndStatusInOrderByGroupCodeAscVersionAsc(Collection<String> statuses);

    Optional<DataGroupSummary> findByParentGroupIdAndStatusAndActiveTrue(String parentGroupId, String status);

    Optional<DataGroupSummary> findByIdAndStatusAndActiveTrue(String id, String status);

    @Query("SELECT COALESCE(MAX(g.version), 1) FROM DataGroupEntity g WHERE g.groupCode = :groupCode")
    int findMaxVersionByGroupCode(@Param("groupCode") String groupCode);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            UPDATE DataGroupEntity g
            SET g.active = false
            WHERE g.id = :id OR (g.parentGroupId = :id AND g.status = 'PENDING_APPROVAL')
            """)
    int deactivateGroupAndPendingDrafts(@Param("id") String id);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE DataGroupEntity g SET g.status = :status WHERE g.id = :id")
    int updateStatusById(@Param("id") String id, @Param("status") String status);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE DataGroupEntity g SET g.status = 'ACTIVE', g.checkerId = :checkerId WHERE g.id = :id")
    int promoteDraft(@Param("id") String id, @Param("checkerId") String checkerId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM DataGroupEntity g WHERE g.id = :id AND g.status = 'PENDING_APPROVAL'")
    int deletePendingById(@Param("id") String id);
}
