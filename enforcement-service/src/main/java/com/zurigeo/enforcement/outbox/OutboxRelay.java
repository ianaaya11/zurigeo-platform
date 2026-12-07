package com.zurigeo.enforcement.outbox;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Publishes outbox rows to Kafka in insertion order, at-least-once.
 *
 * <ul>
 *   <li>Each send waits for the broker's acknowledgement before the row is marked published.</li>
 *   <li>On the first failure the batch stops, so later events never overtake an earlier one; the
 *       failed row is retried on the next poll.</li>
 *   <li>A crash between "acknowledged" and "marked" re-sends that row. Consumers are idempotent
 *       (notification-service de-duplicates per event), so that is safe.</li>
 * </ul>
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxRepository outbox;
    private final KafkaTemplate<String, String> kafka;
    private final OutboxProperties props;

    /**
     * Builds a private String-serialising template from Boot's producer settings. Payloads are already
     * JSON; the default JSON serializer would quote them. (Not a bean: a second KafkaTemplate bean would
     * make Boot skip its own.)
     */
    @Autowired
    public OutboxRelay(OutboxRepository outbox, ProducerFactory<String, Object> producerFactory,
                       OutboxProperties props, MeterRegistry meters) {
        this(outbox, stringTemplate(producerFactory), props, meters);
    }

    OutboxRelay(OutboxRepository outbox, KafkaTemplate<String, String> kafka, OutboxProperties props,
                MeterRegistry meters) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.props = props;
        // A rising value means Kafka is unreachable: alert on it.
        Gauge.builder("zurigeo.outbox.pending", outbox, OutboxRepository::countByPublishedAtIsNull)
                .description("Outbox events not yet published to Kafka").register(meters);
    }

    private static KafkaTemplate<String, String> stringTemplate(ProducerFactory<String, Object> factory) {
        Map<String, Object> config = new HashMap<>(factory.getConfigurationProperties());
        config.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        config.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        return new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(config));
    }

    /** Returns how many rows were published. */
    @Scheduled(fixedDelayString = "${zurigeo.outbox.poll-interval:500ms}")
    @Transactional
    public int relay() {
        List<OutboxMessage> batch = outbox.lockNextBatch(props.batchSize());
        int sent = 0;
        for (OutboxMessage m : batch) {
            try {
                kafka.send(m.getTopic(), m.getMessageKey(), m.getPayload())
                        .get(props.sendTimeout().toMillis(), TimeUnit.MILLISECONDS);
                m.markPublished(Instant.now());
                sent++;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                m.markFailed("interrupted");
                break;
            } catch (Exception e) {
                m.markFailed(e.getMessage());
                log.warn("Outbox row {} ({} -> {}) not published, attempt {}: {}", m.getId(), m.getEventType(),
                        m.getTopic(), m.getAttempts(), e.getMessage());
                break;                                  // keep ordering: retry this row first next time
            }
        }
        return sent;
    }

    /** Published rows are only kept for inspection; trim them daily. */
    @Scheduled(cron = "${zurigeo.outbox.cleanup-cron:0 30 3 * * *}")
    @Transactional
    public void cleanup() {
        int deleted = outbox.deletePublishedBefore(Instant.now().minus(props.retainPublished()));
        if (deleted > 0) {
            log.info("Deleted {} published outbox rows older than {}", deleted, props.retainPublished());
        }
    }
}
