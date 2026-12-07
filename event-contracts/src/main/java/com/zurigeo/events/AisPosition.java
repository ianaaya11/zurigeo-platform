package com.zurigeo.events;

import java.time.Instant;

/**
 * One AIS position report.
 *
 * @param shipType AIS ship-type code (30 = fishing); null when the static report hasn't been seen
 */
public record AisPosition(
        String mmsi,
        Instant timestamp,
        double lat,
        double lon,
        Double speedKnots,
        Double courseDeg,
        Integer shipType,
        String vesselName) {

    public static final int SHIP_TYPE_FISHING = 30;

    public boolean isFishingVessel() {
        return shipType != null && shipType == SHIP_TYPE_FISHING;
    }
}
