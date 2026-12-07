package com.zurigeo.enforcement.messaging;

import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

import com.zurigeo.enforcement.common.ConflictException;
import com.zurigeo.events.Topics;

/**
 * Listener error handling: transient failures (database blip, a lost race on a new alert's unique
 * key) are retried with exponential back-off; malformed events go straight to the dead-letter
 * topic. Either way the partition keeps moving, so one poison message cannot stall the pipeline.
 */
@Configuration
public class KafkaConfig {

    @Bean
    DefaultErrorHandler kafkaErrorHandler(KafkaTemplate<String, Object> jsonTemplate,
                                          ProducerFactory<String, Object> producerFactory) {
        // Records that failed deserialization carry raw bytes, so they need a byte[] producer.
        Map<String, Object> bytesConfig = new java.util.HashMap<>(producerFactory.getConfigurationProperties());
        bytesConfig.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        bytesConfig.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, ByteArraySerializer.class);
        KafkaTemplate<String, byte[]> bytesTemplate = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(bytesConfig));

        Map<Class<?>, KafkaOperations<?, ?>> templates = new LinkedHashMap<>();
        templates.put(byte[].class, bytesTemplate);
        templates.put(Object.class, jsonTemplate);

        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(templates,
                (record, ex) -> new TopicPartition(Topics.DETECTIONS_DLT, -1));   // -1: let Kafka choose

        ExponentialBackOff backOff = new ExponentialBackOff(500L, 2.0);
        backOff.setMaxAttempts(4);                                                 // ~0.5s, 1s, 2s, 4s
        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
        handler.addNotRetryableExceptions(IllegalArgumentException.class, ConflictException.class);
        return handler;
    }

    /** Topics for local/dev. On MSK, topics are provisioned by infrastructure code and auto-create is off. */
    @Bean
    KafkaAdmin.NewTopics zurigeoTopics(@Value("${zurigeo.kafka.partitions:3}") int partitions,
                                       @Value("${zurigeo.kafka.replicas:1}") int replicas) {
        return new KafkaAdmin.NewTopics(
                TopicBuilder.name(Topics.DETECTIONS).partitions(partitions).replicas(replicas).build(),
                TopicBuilder.name(Topics.DETECTIONS_DLT).partitions(partitions).replicas(replicas).build(),
                TopicBuilder.name(Topics.ALERTS).partitions(partitions).replicas(replicas).build(),
                TopicBuilder.name(Topics.CASES).partitions(partitions).replicas(replicas).build());
    }
}
