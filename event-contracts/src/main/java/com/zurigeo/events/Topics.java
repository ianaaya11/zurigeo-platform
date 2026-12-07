package com.zurigeo.events;

/** Kafka topic names. Versioned so a breaking schema change ships as a new topic, not a surprise. */
public final class Topics {
    /**
     * Screened-ready detections for BOTH domains. Mining patches come straight from the Python/Earth
     * Engine engine; fishing detections arrive here after vessel-tracking-service has correlated them
     * with AIS and the licensed-vessel register.
     */
    public static final String DETECTIONS = "zurigeo.detections.v1";
    /** Poison detections that failed processing after retries (dead-letter topic). */
    public static final String DETECTIONS_DLT = "zurigeo.detections.v1.DLT";
    /** Raw vessel detections (GFW SAR / Sentinel-2) from the Python ingester, before AIS correlation. */
    public static final String VESSEL_DETECTIONS = "zurigeo.vessel-detections.v1";
    /** AIS position reports, keyed by MMSI. */
    public static final String AIS_POSITIONS = "zurigeo.ais-positions.v1";
    /** Coastal radar track updates, keyed by station/track. Continuous, and sees boats without AIS. */
    public static final String RADAR_TRACKS = "zurigeo.radar-tracks.v1";
    /** Fisheries Commission licensed-vessel register, keyed by MMSI. Compacted: latest entry per vessel. */
    public static final String LICENSED_VESSELS = "zurigeo.licensed-vessels.v1";
    /** Alerts raised or escalated by the enforcement service. */
    public static final String ALERTS = "zurigeo.alerts.v1";
    /** Enforcement-case lifecycle changes. */
    public static final String CASES = "zurigeo.cases.v1";

    private Topics() {}
}
