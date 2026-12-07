package com.zurigeo.events;

import java.time.Instant;

/**
 * One AIS position report.
 *
 * @param shipType AIS ship-type code (30 = fishing); null when the static report hasn't been seen
 * @param lengthM  length overall from the AIS static report (dimension to bow + to stern); null when unknown
 */
public record AisPosition(
        String mmsi,
        Instant timestamp,
        double lat,
        double lon,
        Double speedKnots,
        Double courseDeg,
        Integer shipType,
        String vesselName,
        Double lengthM) {

    public static final int SHIP_TYPE_FISHING = 30;

    /** A position report without static dimensions. */
    public AisPosition(String mmsi, Instant timestamp, double lat, double lon, Double speedKnots, Double courseDeg,
                       Integer shipType, String vesselName) {
        this(mmsi, timestamp, lat, lon, speedKnots, courseDeg, shipType, vesselName, null);
    }

    public boolean isFishingVessel() {
        return shipType != null && shipType == SHIP_TYPE_FISHING;
    }
}
