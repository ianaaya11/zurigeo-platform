package com.zurigeo.enforcement.cases;

import java.time.Instant;
import java.util.List;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.zurigeo.enforcement.alert.Alert;
import com.zurigeo.enforcement.alert.AlertActionType;
import com.zurigeo.enforcement.alert.AlertService;
import com.zurigeo.enforcement.common.ConflictException;
import com.zurigeo.enforcement.common.Domain;
import com.zurigeo.enforcement.common.NotFoundException;
import com.zurigeo.enforcement.security.CurrentUser;
import com.zurigeo.enforcement.security.Role;
import com.zurigeo.events.CaseEvent;

/**
 * Case workflow. Coarse role rules are in SecurityConfig; the ownership rule (an officer may only
 * move cases assigned to them) is here, where the data is.
 */
@Service
@Transactional(readOnly = true)
public class CaseService {

    private final CaseRepository cases;
    private final CaseHistoryRepository history;
    private final AlertService alerts;
    private final ApplicationEventPublisher events;

    public CaseService(CaseRepository cases, CaseHistoryRepository history, AlertService alerts,
                       ApplicationEventPublisher events) {
        this.cases = cases;
        this.history = history;
        this.alerts = alerts;
        this.events = events;
    }

    /** Opens a case from an alert (one case per alert) and acknowledges the alert. */
    @Transactional
    public EnforcementCase open(long alertId, String title, String notes, CurrentUser user) {
        Alert alert = alerts.get(alertId);
        if (cases.existsByAlertId(alertId)) {
            throw new ConflictException("Alert " + alertId + " already has a case");
        }
        EnforcementCase c = cases.save(EnforcementCase.fromAlert(alert, title, notes, user.name()));
        history.save(new CaseHistory(c.getId(), CaseEvent.OPENED, null, c.getStatus(), null, notes, user.name()));
        alerts.actIfAllowed(alertId, AlertActionType.ACKNOWLEDGE, "case #" + c.getId() + " opened", user.name());
        publish(CaseEvent.OPENED, c, null, notes, user.name());
        return c;
    }

    @Transactional
    public EnforcementCase assign(long id, String assignee, String note, CurrentUser user) {
        EnforcementCase c = get(id);
        c.assignTo(assignee.trim());
        history.save(new CaseHistory(c.getId(), CaseEvent.ASSIGNED, null, null, c.getAssignee(), note, user.name()));
        publish(CaseEvent.ASSIGNED, c, null, note, user.name());
        return c;
    }

    @Transactional
    public EnforcementCase changeStatus(long id, CaseStatus target, String note, CurrentUser user) {
        EnforcementCase c = get(id);
        if (!user.atLeast(Role.ANALYST) && !user.name().equals(c.getAssignee())) {
            throw new AccessDeniedException("Officers can only update cases assigned to them");
        }
        CaseStatus from = c.moveTo(target);
        history.save(new CaseHistory(c.getId(), CaseEvent.STATUS_CHANGED, from, target, null, note, user.name()));
        if (target.isTerminal() && c.getAlertId() != null) {
            alerts.actIfAllowed(c.getAlertId(), AlertActionType.RESOLVE,
                    "case #" + c.getId() + " " + target.name().toLowerCase(), user.name());
        }
        publish(CaseEvent.STATUS_CHANGED, c, from, note, user.name());
        return c;
    }

    public EnforcementCase get(long id) {
        return cases.findById(id).orElseThrow(() -> new NotFoundException("Case", id));
    }

    public Page<EnforcementCase> search(Domain domain, CaseStatus status, String assignee, Pageable pageable) {
        return cases.search(domain, status, assignee, pageable);
    }

    public List<CaseHistory> history(long id) {
        get(id);
        return history.findByCaseIdOrderByCreatedAtAscIdAsc(id);
    }

    private void publish(String type, EnforcementCase c, CaseStatus from, String note, String actor) {
        events.publishEvent(new CaseEvent(type, c.getId(), c.getAlertId(), from == null ? null : from.name(),
                c.getStatus().name(), c.getAssignee(), actor, note, Instant.now()));
    }
}
