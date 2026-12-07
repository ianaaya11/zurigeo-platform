package com.zurigeo.vessel.correlation;

import com.zurigeo.events.AisPosition;

/**
 * Two slow vessels seen close together at one moment. {@code mmsiA < mmsiB}, so both vessels'
 * reports produce the same pair key.
 */
public record Contact(String mmsiA, String mmsiB, long timeMillis, double lat, double lon, double distanceMeters,
                      Integer shipTypeA, Integer shipTypeB) {

    public static Contact of(AisPosition p, AisPosition q, double distance) {
        boolean pFirst = p.mmsi().compareTo(q.mmsi()) < 0;
        AisPosition a = pFirst ? p : q;
        AisPosition b = pFirst ? q : p;
        return new Contact(a.mmsi(), b.mmsi(), Math.max(p.timestamp().toEpochMilli(), q.timestamp().toEpochMilli()),
                (p.lat() + q.lat()) / 2, (p.lon() + q.lon()) / 2, distance, a.shipType(), b.shipType());
    }

    public String pairKey() {
        return mmsiA + "|" + mmsiB;
    }
}
