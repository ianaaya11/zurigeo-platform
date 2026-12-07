package com.zurigeo.vessel.correlation;

import com.zurigeo.events.AisPosition;
import com.zurigeo.events.RadarTrackPoint;
import com.zurigeo.events.VesselDetectionEvent;

/**
 * Envelope so AIS reports, satellite detections and radar-only track points can share one repartition
 * topic. Exactly one is set.
 */
public record CellInput(AisPosition ais, VesselDetectionEvent detection, RadarTrackPoint radar) {

    public static CellInput of(AisPosition ais) {
        return new CellInput(ais, null, null);
    }

    public static CellInput of(VesselDetectionEvent detection) {
        return new CellInput(null, detection, null);
    }

    public static CellInput of(RadarTrackPoint radar) {
        return new CellInput(null, null, radar);
    }
}
