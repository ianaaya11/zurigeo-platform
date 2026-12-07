package com.zurigeo.enforcement.live;

import java.io.IOException;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.zurigeo.enforcement.common.ConflictException;

/**
 * Open server-sent-event connections (the dashboard's live feed) and fan-out to them. Events come from
 * Kafka, not from this instance's own transactions, so every replica pushes every alert and case
 * change, whichever replica made it.
 */
@Component
public class LiveEvents {

    private static final Logger log = LoggerFactory.getLogger(LiveEvents.class);
    /** Clients reconnect after this; keeps dead connections from piling up behind proxies. */
    static final Duration CONNECTION_LIFETIME = Duration.ofMinutes(30);
    static final int MAX_CONNECTIONS = 500;

    private final Set<SseEmitter> emitters = ConcurrentHashMap.newKeySet();

    public SseEmitter subscribe() {
        if (emitters.size() >= MAX_CONNECTIONS) {
            throw new ConflictException("Too many live connections; retry later");
        }
        SseEmitter emitter = newEmitter();
        emitters.add(emitter);
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> emitters.remove(emitter));
        emitter.onError(e -> emitters.remove(emitter));
        send(emitter, SseEmitter.event().name("ready").data("{}", MediaType.APPLICATION_JSON));
        return emitter;
    }

    /** Pushes one event (the Kafka payload, already JSON) to every open connection. */
    public void publish(String eventName, String json) {
        for (SseEmitter emitter : emitters) {
            send(emitter, SseEmitter.event().name(eventName).data(json, MediaType.APPLICATION_JSON));
        }
    }

    /** A comment line every 20 s: load balancers close connections that look idle. */
    @Scheduled(fixedDelay = 20_000)
    void heartbeat() {
        for (SseEmitter emitter : emitters) {
            send(emitter, SseEmitter.event().comment("keep-alive"));
        }
    }

    int connections() {
        return emitters.size();
    }

    SseEmitter newEmitter() {
        return new SseEmitter(CONNECTION_LIFETIME.toMillis());
    }

    private void send(SseEmitter emitter, SseEmitter.SseEventBuilder event) {
        try {
            emitter.send(event);
        } catch (IOException | IllegalStateException e) {
            log.debug("Dropping a live connection: {}", e.getMessage());
            emitters.remove(emitter);
            emitter.completeWithError(e);
        }
    }
}
