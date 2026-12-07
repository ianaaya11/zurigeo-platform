package com.zurigeo.enforcement.outbox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class OutboxRelayTest {

    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
    private final OutboxRepository repo = mock(OutboxRepository.class);
    private final OutboxRelay relay = new OutboxRelay(repo, kafka,
            new OutboxProperties(100, Duration.ofSeconds(1), Duration.ofDays(7)), new SimpleMeterRegistry());

    private static OutboxMessage msg(String key) {
        return new OutboxMessage("zurigeo.alerts.v1", key, "{\"k\":\"" + key + "\"}", "AlertEvent:RAISED");
    }

    @Test
    void stopsAtTheFirstFailureSoLaterEventsNeverOvertakeEarlierOnes() {
        OutboxMessage first = msg("a");
        OutboxMessage second = msg("b");
        OutboxMessage third = msg("c");
        when(repo.lockNextBatch(100)).thenReturn(List.of(first, second, third));
        when(kafka.send(anyString(), eq("a"), anyString()))
                .thenReturn(CompletableFuture.completedFuture((SendResult<String, String>) null));
        when(kafka.send(anyString(), eq("b"), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker unavailable")));

        assertThat(relay.relay()).isEqualTo(1);

        assertThat(first.getPublishedAt()).isNotNull();
        assertThat(second.getPublishedAt()).isNull();
        assertThat(second.getAttempts()).isEqualTo(1);
        assertThat(second.getLastError()).contains("broker unavailable");
        assertThat(third.getAttempts()).isZero();
        verify(kafka, never()).send(anyString(), eq("c"), anyString());
    }

    @Test
    void aRetriedRowIsPublishedOnTheNextPoll() {
        OutboxMessage m = msg("a");
        when(repo.lockNextBatch(100)).thenReturn(List.of(m));
        when(kafka.send(anyString(), eq("a"), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("down")))
                .thenReturn(CompletableFuture.completedFuture((SendResult<String, String>) null));

        assertThat(relay.relay()).isZero();
        assertThat(relay.relay()).isEqualTo(1);
        assertThat(m.getPublishedAt()).isNotNull();
        assertThat(m.getAttempts()).isEqualTo(2);
        assertThat(m.getLastError()).isNull();
    }

    @Test
    void sendsThePayloadVerbatimToTheRecordedTopicAndKey() {
        OutboxMessage m = msg("k1");
        when(repo.lockNextBatch(100)).thenReturn(List.of(m));
        when(kafka.send("zurigeo.alerts.v1", "k1", "{\"k\":\"k1\"}"))
                .thenReturn(CompletableFuture.completedFuture((SendResult<String, String>) null));
        assertThat(relay.relay()).isEqualTo(1);
    }
}
