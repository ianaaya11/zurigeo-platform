package com.zurigeo.enforcement.detection;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.zurigeo.enforcement.common.Domain;

public interface DetectionRepository extends JpaRepository<Detection, Long> {

    @EntityGraph(attributePaths = {"zone", "alert"})
    Optional<Detection> findByDetectionId(String detectionId);

    @EntityGraph(attributePaths = {"zone", "alert"})
    @Query("""
            SELECT d FROM Detection d
            WHERE (:domain IS NULL OR d.domain = :domain)
              AND (:outcome IS NULL OR d.outcome = :outcome)
              AND (:alertId IS NULL OR d.alert.id = :alertId)
            """)
    Page<Detection> search(@Param("domain") Domain domain, @Param("outcome") Outcome outcome,
                           @Param("alertId") Long alertId, Pageable pageable);
}
