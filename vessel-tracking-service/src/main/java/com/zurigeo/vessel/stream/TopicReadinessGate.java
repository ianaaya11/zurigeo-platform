package com.zurigeo.vessel.stream;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.TopicDescription;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.stereotype.Component;

import com.zurigeo.events.Topics;

/**
 * Holds start-up until the service's topics are visible with partitions. KafkaAdmin creates them,
 * but on a fresh broker the metadata can lag by a moment, and Kafka Streams fails fast when a
 * GlobalKTable's topic has no partitions yet. Runs in an early lifecycle phase, i.e. after topic
 * creation and before the StreamsBuilderFactoryBean starts.
 */
@Component
public class TopicReadinessGate implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(TopicReadinessGate.class);
    private static final List<String> TOPICS = List.of(Topics.VESSEL_DETECTIONS, Topics.AIS_POSITIONS, Topics.RADAR_TRACKS,
            Topics.LICENSED_VESSELS, Topics.DETECTIONS);
    private static final Duration TIMEOUT = Duration.ofSeconds(60);

    private final KafkaAdmin admin;
    private volatile boolean running;

    public TopicReadinessGate(KafkaAdmin admin) {
        this.admin = admin;
    }

    @Override
    public void start() {
        long deadline = System.nanoTime() + TIMEOUT.toNanos();
        try (AdminClient client = AdminClient.create(admin.getConfigurationProperties())) {
            while (true) {
                try {
                    Map<String, TopicDescription> found = client.describeTopics(TOPICS).allTopicNames()
                            .get(5, TimeUnit.SECONDS);
                    if (found.values().stream().allMatch(d -> !d.partitions().isEmpty())) {
                        log.info("Topics ready: {}", TOPICS);
                        running = true;
                        return;
                    }
                } catch (Exception e) {
                    log.debug("Topics not ready yet: {}", e.getMessage());
                }
                if (System.nanoTime() > deadline) {
                    throw new IllegalStateException("Kafka topics " + TOPICS + " not available after " + TIMEOUT);
                }
                Thread.sleep(500);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for Kafka topics", e);
        }
    }

    @Override
    public void stop() {
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /** Far below the default phase of StreamsBuilderFactoryBean, so this always completes first. */
    @Override
    public int getPhase() {
        return Integer.MIN_VALUE + 1000;
    }
}
