package com.ias.entitlement.api.repository;

import com.ias.entitlement.api.entity.EntitlementDefinitionEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface EntitlementDefinitionRepository extends JpaRepository<EntitlementDefinitionEntity, String> {

    @Query("""
            SELECT ed FROM EntitlementDefinitionEntity ed
            JOIN FETCH ed.workflow w
            WHERE ed.active = true AND w.active = true
            ORDER BY w.workflowId ASC, ed.entitlementId ASC
            """)
    List<EntitlementDefinitionEntity> findAllActiveWithActiveWorkflow();
}
