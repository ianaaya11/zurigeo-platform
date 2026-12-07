package com.zurigeo.enforcement.alert;

import java.util.Optional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.zurigeo.enforcement.common.Domain;

import jakarta.persistence.LockModeType;

public interface AlertRepository extends JpaRepository<Alert, Long> {

    /** Row-locked so parallel consumers hitting the same hotspot count every occurrence exactly once. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Alert a WHERE a.alertKey = :key")
    Optional<Alert> findByAlertKeyForUpdate(@Param("key") String key);

    @Query("""
            SELECT a FROM Alert a
            WHERE (:domain IS NULL OR a.domain = :domain)
              AND (:status IS NULL OR a.status = :status)
              AND (:severity IS NULL OR a.severity = :severity)
            """)
    Page<Alert> search(@Param("domain") Domain domain, @Param("status") AlertStatus status,
                       @Param("severity") Severity severity, Pageable pageable);
}
