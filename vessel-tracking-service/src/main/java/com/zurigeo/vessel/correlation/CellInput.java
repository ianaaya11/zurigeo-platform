package com.zurigeo.vessel.correlation;

import com.zurigeo.events.AisPosition;
import com.zurigeo.events.VesselDetectionEvent;

/** Envelope so AIS reports and detections can share one repartition topic and one processor. Exactly one is set. */
public record CellInput(AisPosition ais, VesselDetectionEvent detection) {

    public static CellInput of(AisPosition ais) {
        return new CellInput(ais, null);
    }

    public static CellInput of(VesselDetectionEvent detection) {
        return new CellInput(null, detection);
    }
}
