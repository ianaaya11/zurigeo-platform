package com.zurigeo.enforcement.alert;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AlertActionRepository extends JpaRepository<AlertAction, Long> {

    List<AlertAction> findByAlertIdOrderByCreatedAtAscIdAsc(Long alertId);
}
