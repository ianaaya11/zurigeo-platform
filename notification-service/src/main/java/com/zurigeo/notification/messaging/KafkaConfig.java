package com.zurigeo.notification.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

import com.zurigeo.events.Topics;

import tools.jackson.core.JacksonException;

/**
 * Channel failures (webhook down) are retried with back-off; malformed events are skipped at once.
 * After retries the record is logged and skipped: a missed push is visible in the app anyway,
 * so it should not block every later notification.
 */
@Configuration
public class KafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConfig.class);

    @Bean
    DefaultErrorHandler kafkaErrorHandler() {
        ExponentialBackOff backOff = new ExponentialBackOff(1000L, 2.0);
        backOff.setMaxAttempts(5);   // ~1s, 2s, 4s, 8s, 16s
        DefaultErrorHandler handler = new DefaultErrorHandler((record, ex) ->
                log.error("Giving up on {}-{}@{}: {}", record.topic(), record.partition(), record.offset(),
                        ex.getMessage()), backOff);
        handler.addNotRetryableExceptions(JacksonException.class, IllegalArgumentException.class);
        return handler;
    }

    /**
     * Declares the topics this service consumes (no-op if enforcement-service already created them),
     * so start-up order doesn't matter and the consumer never waits on a metadata refresh.
     */
    @Bean
    KafkaAdmin.NewTopics consumedTopics(@Value("${zurigeo.kafka.partitions:3}") int partitions,
                                        @Value("${zurigeo.kafka.replicas:1}") int replicas) {
        return new KafkaAdmin.NewTopics(
                TopicBuilder.name(Topics.ALERTS).partitions(partitions).replicas(replicas).build(),
                TopicBuilder.name(Topics.CASES).partitions(partitions).replicas(replicas).build());
    }
}
