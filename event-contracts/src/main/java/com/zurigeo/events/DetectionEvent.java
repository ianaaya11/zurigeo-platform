package com.zurigeo.events;

import java.time.Instant;
import java.time.LocalDate;

/**
 * One satellite detection to screen: a disturbance patch (MINING) or a vessel (FISHING).
 *
 * @param detectionId  globally unique id (GFW DETECT_ID for vessels); consumers use it for
 *                     idempotency, so re-delivery and re-pulls are safe
 * @param sweepId      the monitoring run that produced it
 * @param domain       {@link Domains#MINING} or {@link Domains#FISHING}
 * @param imageryStart start of the imagery window. Permits are judged against the imagery dates, not
 *                     today, so a licence live when the change happened still counts
 * @param imageryEnd   end of the imagery window (same day as start for a single vessel pass)
 * @param kind         e.g. VEGETATION_LOSS, BARE_SOIL, TURBID_WATER, SAR_VESSEL, OPTICAL_VESSEL,
 *                     AIS_LOITERING (a vessel's AIS track, not an image: start..end of the stretch)
 * @param confidence   classifier confidence 0..1
 * @param vessel       vessel evidence; required for FISHING, null for MINING
 */
public record DetectionEvent(
        String detectionId,
        String sweepId,
        String domain,
        Instant detectedAt,
        LocalDate imageryStart,
        LocalDate imageryEnd,
        double lat,
        double lon,
        double areaKm2,
        String region,
        String district,
        String kind,
        double confidence,
        VesselInfo vessel) {}
