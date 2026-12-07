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
 * @param source       e.g. GFW_SAR, GFW_SENTINEL2, CLIENT_SAR, CLIENT_OPTICAL, VIIRS
 * @param smallCraftAlongside set on a derived SMALL_CRAFT_ALONGSIDE detection: how many small targets of
 *                     the same pass were next to this large one. Sources leave it null (or set it if
 *                     they already cluster their detections)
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
        String source,
        Integer smallCraftAlongside) {

    public static final String KIND_SMALL_CRAFT_ALONGSIDE = "SMALL_CRAFT_ALONGSIDE";

    /** A plain detection as sources publish it. */
    public VesselDetectionEvent(String detectionId, String sweepId, Instant detectedAt, double lat, double lon,
                                Double lengthM, double confidence, String kind, Boolean aisMatched, String mmsi,
                                String source) {
        this(detectionId, sweepId, detectedAt, lat, lon, lengthM, confidence, kind, aisMatched, mmsi, source, null);
    }

    /** Derived detection: this (large) vessel with {@code count} small craft alongside, in the same image. */
    public VesselDetectionEvent withSmallCraftAlongside(int count) {
        return new VesselDetectionEvent("alongside:" + detectionId, sweepId, detectedAt, lat, lon, lengthM, confidence,
                KIND_SMALL_CRAFT_ALONGSIDE, aisMatched, mmsi, source, count);
    }
}
