package com.zurigeo.events;

import java.time.Instant;

/**
 * Emitted when an alert is first raised (RAISED) or a repeat detection hits an existing alert (ESCALATED).
 */
public record AlertEvent(
        String eventType,      // RAISED | ESCALATED
        long alertId,
        String alertKey,
        String domain,         // MINING | FISHING
        String type,           // UNLICENSED_MINING | EXPIRED_LICENCE | DARK_VESSEL_IEZ | DARK_VESSEL_MPA | ...
        String severity,       // HIGH | MEDIUM | LOW
        String region,
        String district,
        Double lat,
        Double lon,
        int occurrences,
        String message,
        Instant occurredAt) {

    public static final String RAISED = "RAISED";
    public static final String ESCALATED = "ESCALATED";
}
