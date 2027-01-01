package com.ias.entitlement.api.repository;

import com.ias.entitlement.api.entity.WorkflowEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WorkflowRepository extends JpaRepository<WorkflowEntity, String> {
}
