package com.zurigeo.enforcement.cases;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CaseHistoryRepository extends JpaRepository<CaseHistory, Long> {

    List<CaseHistory> findByCaseIdOrderByCreatedAtAscIdAsc(Long caseId);
}
