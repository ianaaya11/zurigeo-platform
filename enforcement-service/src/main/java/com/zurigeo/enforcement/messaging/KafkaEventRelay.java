package com.zurigeo.enforcement.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import com.zurigeo.events.AlertEvent;
import com.zurigeo.events.CaseEvent;
import com.zurigeo.events.Topics;

/**
 * Sends domain events to Kafka only AFTER the database transaction commits, so consumers never
 * hear about an alert or case that was rolled back.
 *
 * <p>Trade-off: if the broker is down right after commit, the event is logged and lost
 * (at-most-once). The production fix is a transactional outbox table relayed by a poller or
 * Debezium. Noted as a follow-up rather than hidden.
 */
@Component
public class KafkaEventRelay {

    private static final Logger log = LoggerFactory.getLogger(KafkaEventRelay.class);

    private final KafkaTemplate<String, Object> kafka;

    public KafkaEventRelay(KafkaTemplate<String, Object> kafka) {
        this.kafka = kafka;
    }

    @TransactionalEventListener
    public void onAlert(AlertEvent e) {
        send(Topics.ALERTS, e.alertKey(), e);
    }

    @TransactionalEventListener
    public void onCase(CaseEvent e) {
        send(Topics.CASES, String.valueOf(e.caseId()), e);
    }

    private void send(String topic, String key, Object event) {
        kafka.send(topic, key, event).whenComplete((result, ex) -> {
            if (ex != null) {
                log.error("Failed to publish {} to {} (key {}): {}", event.getClass().getSimpleName(), topic, key,
                        ex.getMessage());
            }
        });
    }
}
