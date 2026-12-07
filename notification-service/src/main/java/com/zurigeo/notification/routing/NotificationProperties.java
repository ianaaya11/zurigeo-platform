package com.zurigeo.notification.routing;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param alertMinSeverity lowest alert severity that notifies the duty team (HIGH | MEDIUM | LOW)
 * @param dedupeCapacity   how many recent event keys to remember for duplicate suppression
 */
@ConfigurationProperties("zurigeo.notify")
public record NotificationProperties(
        @DefaultValue("HIGH") String alertMinSeverity,
        @DefaultValue("10000") int dedupeCapacity) {

    public static NotificationProperties defaults() {
        return new NotificationProperties("HIGH", 10_000);
    }
}
