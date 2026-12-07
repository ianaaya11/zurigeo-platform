package com.zurigeo.notification.messaging;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.zurigeo.events.AlertEvent;
import com.zurigeo.events.CaseEvent;
import com.zurigeo.events.Topics;
import com.zurigeo.notification.channel.Dispatcher;
import com.zurigeo.notification.routing.Router;

import tools.jackson.databind.json.JsonMapper;

/**
 * Records arrive as JSON strings and are mapped per topic, so the contract is "this topic carries
 * this record", not a Java type header (producers do not need to be Java).
 */
@Component
public class EventListeners {

    private final JsonMapper json;
    private final Router router;
    private final Dispatcher dispatcher;

    public EventListeners(JsonMapper json, Router router, Dispatcher dispatcher) {
        this.json = json;
        this.router = router;
        this.dispatcher = dispatcher;
    }

    @KafkaListener(topics = Topics.ALERTS)
    public void onAlert(String payload) {
        router.route(json.readValue(payload, AlertEvent.class)).ifPresent(dispatcher::dispatch);
    }

    @KafkaListener(topics = Topics.CASES)
    public void onCase(String payload) {
        router.route(json.readValue(payload, CaseEvent.class)).ifPresent(dispatcher::dispatch);
    }
}
