package com.zurigeo.enforcement.alert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.zurigeo.enforcement.common.ConflictException;
import com.zurigeo.enforcement.common.Domain;

class AlertTest {

    private static final Instant T0 = Instant.parse("2026-11-01T00:00:00Z");

    private static Alert medium() {
        return new Alert("k", AlertType.DARK_VESSEL_EEZ, Severity.MEDIUM, null, null, 4.0, -1.0, null, "msg", T0);
    }

    @Test
    void domainComesFromType() {
        assertThat(medium().getDomain()).isEqualTo(Domain.FISHING);
    }

    @Test
    void repeatedActivityEscalatesAtThreshold() {
        Alert a = medium();
        assertThat(a.recordOccurrence(T0.plusSeconds(60), Severity.MEDIUM, 3)).isFalse();   // 2nd
        assertThat(a.getSeverity()).isEqualTo(Severity.MEDIUM);
        assertThat(a.recordOccurrence(T0.plusSeconds(120), Severity.MEDIUM, 3)).isTrue();   // 3rd
        assertThat(a.getSeverity()).isEqualTo(Severity.HIGH);
        assertThat(a.getOccurrences()).isEqualTo(3);
        assertThat(a.recordOccurrence(T0.plusSeconds(180), Severity.MEDIUM, 3)).isFalse();  // already HIGH
    }

    @Test
    void aWorseDetectionLiftsSeverityImmediately() {
        Alert a = medium();
        assertThat(a.recordOccurrence(T0.plusSeconds(60), Severity.HIGH, 3)).isTrue();
        assertThat(a.getSeverity()).isEqualTo(Severity.HIGH);
    }

    @Test
    void lastSeenNeverMovesBackwards() {
        Alert a = medium();
        a.recordOccurrence(T0.minusSeconds(3600), Severity.MEDIUM, 3);   // late-arriving older detection
        assertThat(a.getLastSeen()).isEqualTo(T0);
    }

    @Test
    void manualTransitionsFollowTheRules() {
        Alert a = medium();
        assertThat(a.apply(AlertActionType.ACKNOWLEDGE)).isEqualTo(AlertStatus.OPEN);
        assertThatThrownBy(() -> a.apply(AlertActionType.ACKNOWLEDGE)).isInstanceOf(ConflictException.class);
        a.apply(AlertActionType.RESOLVE);
        assertThat(a.getStatus()).isEqualTo(AlertStatus.RESOLVED);
        assertThatThrownBy(() -> a.apply(AlertActionType.RESOLVE)).isInstanceOf(ConflictException.class);
        a.apply(AlertActionType.REOPEN);
        assertThat(a.getStatus()).isEqualTo(AlertStatus.OPEN);
        assertThatThrownBy(() -> a.apply(AlertActionType.REOPEN)).isInstanceOf(ConflictException.class);
    }

    @Test
    void systemActionsCannotBeTakenByPeople() {
        assertThatThrownBy(() -> medium().apply(AlertActionType.ESCALATED)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> medium().apply(AlertActionType.RAISED)).isInstanceOf(ConflictException.class);
    }

    @Test
    void newActivityReopensOnlyResolvedAlerts() {
        Alert a = medium();
        assertThat(a.reopenOnActivity()).isFalse();
        a.apply(AlertActionType.RESOLVE);
        assertThat(a.reopenOnActivity()).isTrue();
        assertThat(a.getStatus()).isEqualTo(AlertStatus.OPEN);
    }
}
