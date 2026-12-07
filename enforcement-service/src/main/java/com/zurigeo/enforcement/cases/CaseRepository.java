package com.zurigeo.enforcement.cases;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.zurigeo.enforcement.common.Domain;

public interface CaseRepository extends JpaRepository<EnforcementCase, Long> {

    boolean existsByAlertId(Long alertId);

    @Query("""
            SELECT c FROM EnforcementCase c
            WHERE (:domain IS NULL OR c.domain = :domain)
              AND (:status IS NULL OR c.status = :status)
              AND (:assignee IS NULL OR c.assignee = :assignee)
            """)
    Page<EnforcementCase> search(@Param("domain") Domain domain, @Param("status") CaseStatus status,
                                 @Param("assignee") String assignee, Pageable pageable);
}
