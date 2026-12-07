package com.zurigeo.vessel;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.kafka.annotation.EnableKafkaStreams;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableKafkaStreams
public class VesselTrackingApplication {

    public static void main(String[] args) {
        SpringApplication.run(VesselTrackingApplication.class, args);
    }
}
