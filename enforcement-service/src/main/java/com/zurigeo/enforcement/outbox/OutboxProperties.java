package com.zurigeo.enforcement.outbox;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param batchSize      rows relayed per poll
 * @param sendTimeout    how long to wait for the broker's acknowledgement of one row
 * @param retainPublished published rows are kept this long for audit/debugging, then deleted
 */
@ConfigurationProperties("zurigeo.outbox")
public record OutboxProperties(
        @DefaultValue("100") int batchSize,
        @DefaultValue("10s") Duration sendTimeout,
        @DefaultValue("7d") Duration retainPublished) {}
