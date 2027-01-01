package com.ias.entitlement.api.repository;

import com.ias.entitlement.api.entity.UserAccessStatusEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface UserAccessStatusRepository extends JpaRepository<UserAccessStatusEntity, String> {

    boolean existsByUserIdAndDisabledTrue(String userId);

    List<UserAccessStatusEntity> findByUserIdInAndDisabledTrue(Collection<String> userIds);
}
