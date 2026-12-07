package com.zurigeo.enforcement.live;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.zurigeo.events.Topics;

/**
 * Feeds {@link LiveEvents} from the alerts and cases topics. A random group id per instance means
 * every replica receives every event (broadcast, not load-sharing), starting from now: a dashboard
 * wants what happens next, not a replay. Payloads are passed through as JSON strings.
 */
@Component
public class LiveEventListener {

    private static final Logger log = LoggerFactory.getLogger(LiveEventListener.class);

    private final LiveEvents live;

    public LiveEventListener(LiveEvents live) {
        this.live = live;
    }

    @KafkaListener(topics = {Topics.ALERTS, Topics.CASES},
            groupId = "${spring.application.name}-live-${random.uuid}",
            properties = {
                    "auto.offset.reset=latest",
                    "value.deserializer=org.apache.kafka.common.serialization.StringDeserializer"
            })
    public void onEvent(ConsumerRecord<String, String> record) {
        try {
            live.publish(Topics.ALERTS.equals(record.topic()) ? "alert" : "case", record.value());
        } catch (RuntimeException e) {
            log.warn("Could not push a live event: {}", e.getMessage());     // never block or dead-letter this feed
        }
    }
}
