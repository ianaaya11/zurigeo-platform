package com.zurigeo.enforcement.outbox;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.zurigeo.events.AlertEvent;
import com.zurigeo.events.CaseEvent;
import com.zurigeo.events.Topics;

import tools.jackson.databind.json.JsonMapper;

/**
 * Turns domain events into outbox rows BEFORE the transaction commits, so the row and the alert or
 * case change it describes commit (or roll back) together. Services keep publishing plain Spring
 * events and stay unaware of Kafka.
 */
@Component
public class OutboxRecorder {

    private final OutboxRepository outbox;
    private final JsonMapper json;

    public OutboxRecorder(OutboxRepository outbox, JsonMapper json) {
        this.outbox = outbox;
        this.json = json;
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void onAlert(AlertEvent e) {
        outbox.save(new OutboxMessage(Topics.ALERTS, e.alertKey(), json.writeValueAsString(e),
                "AlertEvent:" + e.eventType()));
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    public void onCase(CaseEvent e) {
        outbox.save(new OutboxMessage(Topics.CASES, String.valueOf(e.caseId()), json.writeValueAsString(e),
                "CaseEvent:" + e.eventType()));
    }
}
