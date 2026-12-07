package com.zurigeo.vessel.stream;

import org.apache.kafka.common.config.TopicConfig;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.KStream;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;

import com.zurigeo.events.DetectionEvent;
import com.zurigeo.events.Topics;
import com.zurigeo.vessel.VesselTrackingProperties;

@Configuration
public class StreamsConfiguration {

    @Bean
    KStream<String, DetectionEvent> vesselTracking(StreamsBuilder builder, VesselTrackingProperties props) {
        return VesselTrackingTopology.build(builder, props);
    }

    /** Source and sink topics must exist before Kafka Streams starts; declaring them is a no-op if they do. */
    @Bean
    KafkaAdmin.NewTopics vesselTopics(@Value("${zurigeo.kafka.replicas:1}") int replicas,
                                      VesselTrackingProperties props) {
        int p = props.partitions();
        return new KafkaAdmin.NewTopics(
                TopicBuilder.name(Topics.VESSEL_DETECTIONS).partitions(p).replicas(replicas).build(),
                TopicBuilder.name(Topics.AIS_POSITIONS).partitions(p).replicas(replicas).build(),
                TopicBuilder.name(Topics.RADAR_TRACKS).partitions(p).replicas(replicas).build(),
                TopicBuilder.name(Topics.LICENSED_VESSELS).partitions(1).replicas(replicas)
                        .config(TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_COMPACT).build(),
                TopicBuilder.name(Topics.DETECTIONS).partitions(p).replicas(replicas).build());
    }
}
