package com.ias.entitlement.api.repository;

import com.ias.entitlement.api.entity.DataGroupItemEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface DataGroupItemRepository extends JpaRepository<DataGroupItemEntity, String> {

    record GroupItemSummary(
            String id,
            String dataGroupId,
            String staticDataType,
            String staticDataId
    ) {
    }

    @Query("""
            SELECT new com.ias.entitlement.api.repository.DataGroupItemRepository$GroupItemSummary(
                i.id, i.dataGroup.id, i.staticDataType, i.staticDataId
            )
            FROM DataGroupItemEntity i
            WHERE i.dataGroup.id = :dataGroupId
            ORDER BY i.staticDataType ASC, i.staticDataId ASC
            """)
    List<GroupItemSummary> findSummariesByDataGroupId(@Param("dataGroupId") String dataGroupId);

    @Query("""
            SELECT new com.ias.entitlement.api.repository.DataGroupItemRepository$GroupItemSummary(
                i.id, i.dataGroup.id, i.staticDataType, i.staticDataId
            )
            FROM DataGroupItemEntity i
            WHERE i.dataGroup.id IN :dataGroupIds
            ORDER BY i.dataGroup.id ASC, i.staticDataType ASC, i.staticDataId ASC
            """)
    List<GroupItemSummary> findSummariesByDataGroupIdIn(@Param("dataGroupIds") Collection<String> dataGroupIds);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("DELETE FROM DataGroupItemEntity i WHERE i.dataGroup.id = :dataGroupId")
    int deleteByDataGroupId(@Param("dataGroupId") String dataGroupId);
}
