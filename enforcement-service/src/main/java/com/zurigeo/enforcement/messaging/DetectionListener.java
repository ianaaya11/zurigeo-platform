package com.zurigeo.enforcement.messaging;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.zurigeo.enforcement.detection.DetectionService;
import com.zurigeo.events.DetectionEvent;
import com.zurigeo.events.Topics;

/** Consumes detections for both domains. Retries and dead-lettering live in {@link KafkaConfig}. */
@Component
public class DetectionListener {

    private final DetectionService detections;

    public DetectionListener(DetectionService detections) {
        this.detections = detections;
    }

    @KafkaListener(topics = Topics.DETECTIONS, groupId = "${spring.kafka.consumer.group-id:enforcement-service}")
    public void onDetection(DetectionEvent event) {
        detections.ingest(event);
    }
}
