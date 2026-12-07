package com.zurigeo.enforcement.live;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.zurigeo.enforcement.common.ConflictException;

class LiveEventsTest {

    /** An emitter that records what it is sent, or fails like a closed connection. */
    static class FakeEmitter extends SseEmitter {
        final List<SseEventBuilder> sent = new ArrayList<>();
        boolean broken;

        @Override
        public void send(SseEventBuilder event) throws IOException {
            if (broken) {
                throw new IOException("Broken pipe");
            }
            sent.add(event);
        }
    }

    static class TestableLiveEvents extends LiveEvents {
        final List<FakeEmitter> created = new ArrayList<>();

        @Override
        SseEmitter newEmitter() {
            FakeEmitter e = new FakeEmitter();
            created.add(e);
            return e;
        }
    }

    @Test
    void everyOpenConnectionGetsEachEventAfterAReadyEvent() {
        TestableLiveEvents live = new TestableLiveEvents();
        live.subscribe();
        live.subscribe();
        live.publish("alert", "{\"alertId\":1}");
        assertThat(live.created).allSatisfy(e -> assertThat(e.sent).hasSize(2));   // ready + alert
    }

    @Test
    void aClosedConnectionIsDroppedInsteadOfFailingTheOthers() {
        TestableLiveEvents live = new TestableLiveEvents();
        live.subscribe();
        live.subscribe();
        live.created.getFirst().broken = true;
        live.publish("alert", "{}");
        assertThat(live.connections()).isEqualTo(1);
        assertThat(live.created.get(1).sent).hasSize(2);
        live.heartbeat();
        assertThat(live.created.get(1).sent).hasSize(3);
    }

    @Test
    void connectionsAreCapped() {
        TestableLiveEvents live = new TestableLiveEvents();
        for (int i = 0; i < LiveEvents.MAX_CONNECTIONS; i++) {
            live.subscribe();
        }
        assertThatThrownBy(live::subscribe).isInstanceOf(ConflictException.class);
    }
}
