package com.zurigeo.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.core.KafkaTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import com.zurigeo.events.AlertEvent;
import com.zurigeo.events.CaseEvent;
import com.zurigeo.events.Topics;
import com.zurigeo.notification.channel.NotificationChannel;
import com.zurigeo.notification.routing.Notification;

import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(properties = {
        "spring.kafka.consumer.auto-offset-reset=earliest",
        "spring.kafka.producer.key-serializer=org.apache.kafka.common.serialization.StringSerializer",
        "spring.kafka.producer.value-serializer=org.apache.kafka.common.serialization.StringSerializer"
})
@Testcontainers
class NotificationFlowIT {

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer("apache/kafka:4.1.1");

    @TestConfiguration
    static class Recording {
        static final List<Notification> SENT = new CopyOnWriteArrayList<>();

        @Bean
        NotificationChannel recordingChannel() {
            return new NotificationChannel() {
                @Override
                public String name() {
                    return "recording";
                }

                @Override
                public void send(Notification n) {
                    SENT.add(n);
                }
            };
        }
    }

    @Autowired KafkaTemplate<String, String> kafkaTemplate;
    @Autowired JsonMapper json;

    @Test
    void routesAlertsAndAssignmentsEndToEndAndSuppressesRedelivery() throws Exception {
        Instant t = Instant.parse("2026-11-21T10:00:00Z");
        AlertEvent high = new AlertEvent(AlertEvent.RAISED, 41, "k41", "FISHING", "DARK_VESSEL_IEZ", "HIGH",
                null, null, 5.0, -0.8, 1, "Vessel with no AIS match", t);
        AlertEvent medium = new AlertEvent(AlertEvent.RAISED, 42, "k42", "MINING", "UNLICENSED_MINING", "MEDIUM",
                "Western", "Tarkwa-Nsuaem", 5.3, -2.0, 1, "Suspected unlicensed mining", t);
        CaseEvent assigned = new CaseEvent(CaseEvent.ASSIGNED, 9, 41L, null, "REPORTED", "ama", "adwoa", null, t);

        kafkaTemplate.send(Topics.ALERTS, "k41", json.writeValueAsString(high));
        kafkaTemplate.send(Topics.ALERTS, "k41", json.writeValueAsString(high));   // redelivery
        kafkaTemplate.send(Topics.ALERTS, "k42", json.writeValueAsString(medium));
        kafkaTemplate.send(Topics.ALERTS, "junk", "{not json");                       // skipped, not stuck
        kafkaTemplate.send(Topics.CASES, "9", json.writeValueAsString(assigned)).get();

        long deadline = System.nanoTime() + Duration.ofSeconds(45).toNanos();
        while (Recording.SENT.size() < 2 && System.nanoTime() < deadline) {
            Thread.sleep(200);
        }
        Thread.sleep(1000);   // give any wrongly-sent duplicate time to show up

        assertThat(Recording.SENT).extracting(Notification::audience)
                .containsExactlyInAnyOrder(Notification.DUTY_TEAM, "ama");
        assertThat(Recording.SENT).extracting(Notification::title)
                .anyMatch(title -> title.contains("#41"))
                .noneMatch(title -> title.contains("#42"));
    }
}
