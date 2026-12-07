package com.zurigeo.notification.channel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.zurigeo.notification.routing.Notification;
import com.zurigeo.notification.routing.NotificationProperties;

class DispatcherTest {

    static class Recording implements NotificationChannel {
        final List<Notification> sent = new ArrayList<>();
        int failuresLeft;

        @Override
        public String name() {
            return "recording";
        }

        @Override
        public void send(Notification n) {
            if (failuresLeft > 0) {
                failuresLeft--;
                throw new IllegalStateException("channel down");
            }
            sent.add(n);
        }
    }

    private static Notification note(String key) {
        return new Notification(key, Notification.DUTY_TEAM, "HIGH", "t", "b");
    }

    @Test
    void duplicatesAreSuppressed() {
        Recording ch = new Recording();
        Dispatcher d = new Dispatcher(List.of(ch), NotificationProperties.defaults());
        assertThat(d.dispatch(note("a"))).isTrue();
        assertThat(d.dispatch(note("a"))).isFalse();
        assertThat(d.dispatch(note("b"))).isTrue();
        assertThat(ch.sent).hasSize(2);
    }

    @Test
    void aFailedSendIsNotRememberedSoTheRetryGoesOut() {
        Recording ch = new Recording();
        ch.failuresLeft = 1;
        Dispatcher d = new Dispatcher(List.of(ch), NotificationProperties.defaults());
        assertThatThrownBy(() -> d.dispatch(note("a"))).isInstanceOf(IllegalStateException.class);
        assertThat(d.dispatch(note("a"))).isTrue();
        assertThat(ch.sent).hasSize(1);
    }

    @Test
    void memoryIsBounded() {
        Recording ch = new Recording();
        Dispatcher d = new Dispatcher(List.of(ch), new NotificationProperties("HIGH", 2));
        d.dispatch(note("a"));
        d.dispatch(note("b"));
        d.dispatch(note("c"));           // evicts "a"
        assertThat(d.dispatch(note("a"))).isTrue();
        assertThat(d.dispatch(note("c"))).isFalse();
    }
}
