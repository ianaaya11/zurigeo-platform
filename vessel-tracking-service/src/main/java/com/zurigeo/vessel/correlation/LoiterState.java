package com.zurigeo.vessel.correlation;

import com.zurigeo.events.AisPosition;

/** A vessel's current stretch at fishing speed. Immutable; each report produces a new state. */
public record LoiterState(long startMillis, long lastMillis, int reports, double sumLat, double sumLon,
                          double sumSpeed, Integer shipType, boolean emitted) {

    public static LoiterState start(AisPosition a) {
        long t = a.timestamp().toEpochMilli();
        return new LoiterState(t, t, 1, a.lat(), a.lon(), a.speedKnots(), a.shipType(), false);
    }

    public LoiterState add(AisPosition a) {
        return new LoiterState(startMillis, a.timestamp().toEpochMilli(), reports + 1, sumLat + a.lat(),
                sumLon + a.lon(), sumSpeed + a.speedKnots(), a.shipType() != null ? a.shipType() : shipType, emitted);
    }

    public LoiterState markEmitted() {
        return new LoiterState(startMillis, lastMillis, reports, sumLat, sumLon, sumSpeed, shipType, true);
    }

    public long durationMillis() {
        return lastMillis - startMillis;
    }

    public double centroidLat() {
        return sumLat / reports;
    }

    public double centroidLon() {
        return sumLon / reports;
    }

    public double averageSpeed() {
        return sumSpeed / reports;
    }
}
