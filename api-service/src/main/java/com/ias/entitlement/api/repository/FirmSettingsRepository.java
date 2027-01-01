package com.ias.entitlement.api.repository;

import com.ias.entitlement.api.entity.FirmSettingsEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface FirmSettingsRepository extends JpaRepository<FirmSettingsEntity, String> {

    Optional<FirmSettingsEntity> findByFirmIdIgnoreCase(String firmId);

    Optional<FirmSettingsEntity> findByFirmIdIgnoreCaseAndActiveTrue(String firmId);

    List<FirmSettingsEntity> findByActiveTrueOrderByFirmNameAsc();

    @Query("""
            SELECT f FROM FirmSettingsEntity f
            WHERE f.active = true
              AND (LOWER(f.firmId) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(f.firmName) LIKE LOWER(CONCAT('%', :q, '%')))
            ORDER BY f.firmName ASC
            """)
    List<FirmSettingsEntity> searchActiveFirms(@Param("q") String query);
}
