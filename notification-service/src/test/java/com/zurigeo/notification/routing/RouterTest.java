package com.zurigeo.notification.routing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.zurigeo.events.AlertEvent;
import com.zurigeo.events.CaseEvent;

class RouterTest {

    private static final Instant T = Instant.parse("2026-11-21T10:00:00Z");
    private final Router router = new Router(NotificationProperties.defaults());

    static AlertEvent alert(String type, String severity, int occurrences) {
        return new AlertEvent(type, 7, "FISHING:DARK_VESSEL_IEZ:0.0500:100:-17", "FISHING", "DARK_VESSEL_IEZ",
                severity, null, null, 5.02, -0.81, occurrences, "Vessel detected by radar (~42 m) with no AIS match", T);
    }

    static CaseEvent caseEvent(String type, String assignee) {
        return new CaseEvent(type, 3, 7L, null, "REPORTED", assignee, "adwoa", "please visit", T);
    }

    @Test
    void highAlertsGoToTheDutyTeam() {
        Notification n = router.route(alert(AlertEvent.RAISED, "HIGH", 1)).orElseThrow();
        assertThat(n.audience()).isEqualTo(Notification.DUTY_TEAM);
        assertThat(n.title()).contains("HIGH").contains("#7").contains("raised").contains("dark vessel iez");
        assertThat(n.body()).contains("no AIS match").contains("5.0200, -0.8100");
    }

    @Test
    void escalationToHighIsAnnouncedAsEscalated() {
        assertThat(router.route(alert(AlertEvent.ESCALATED, "HIGH", 3)).orElseThrow().title()).contains("escalated");
    }

    @Test
    void alertsBelowThresholdAreNotPushed() {
        assertThat(router.route(alert(AlertEvent.RAISED, "MEDIUM", 1))).isEmpty();
        assertThat(new Router(new NotificationProperties("MEDIUM", 10)).route(alert(AlertEvent.RAISED, "MEDIUM", 1)))
                .isPresent();
    }

    @Test
    void eachEscalationIsADistinctNotification() {
        String first = router.route(alert(AlertEvent.ESCALATED, "HIGH", 3)).orElseThrow().dedupeKey();
        String second = router.route(alert(AlertEvent.ESCALATED, "HIGH", 4)).orElseThrow().dedupeKey();
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void assignmentsGoToTheAssignee() {
        Notification n = router.route(caseEvent(CaseEvent.ASSIGNED, "ama")).orElseThrow();
        assertThat(n.audience()).isEqualTo("ama");
        assertThat(n.body()).contains("adwoa").contains("please visit");
    }

    @Test
    void otherCaseEventsAreNotPushed() {
        assertThat(router.route(caseEvent(CaseEvent.OPENED, null))).isEmpty();
        assertThat(router.route(caseEvent(CaseEvent.STATUS_CHANGED, "ama"))).isEmpty();
    }

    @Test
    void invalidThresholdFailsAtStartup() {
        assertThatThrownBy(() -> new Router(new NotificationProperties("URGENT", 10)))
                .isInstanceOf(IllegalStateException.class);
    }
}
