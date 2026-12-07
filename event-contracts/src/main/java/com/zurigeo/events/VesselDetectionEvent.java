package com.zurigeo.events;

import java.time.Instant;

/**
 * A vessel seen by a satellite, BEFORE AIS correlation. Published by the Python ingester (GFW) or by
 * any other radar/optical source; vessel-tracking-service turns it into a FISHING {@link DetectionEvent}.
 *
 * @param detectionId  stable id from the source (GFW DETECT_ID), used for idempotency downstream
 * @param detectedAt   image acquisition time (not publication time: GFW SAR lags ~5 days)
 * @param kind         SAR_VESSEL | OPTICAL_VESSEL
 * @param aisMatched   set when the SOURCE already matched against AIS (GFW does); null means
 *                     "not matched yet", and vessel-tracking-service does the matching itself
 * @param mmsi         the matched vessel, when the source matched it
 * @param source       e.g. GFW_SAR, GFW_SENTINEL2, CLIENT_SAR
 */
public record VesselDetectionEvent(
        String detectionId,
        String sweepId,
        Instant detectedAt,
        double lat,
        double lon,
        Double lengthM,
        double confidence,
        String kind,
        Boolean aisMatched,
        String mmsi,
        String source) {}
