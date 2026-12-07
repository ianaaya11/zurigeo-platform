package com.zurigeo.vessel.correlation;

import com.zurigeo.events.AisPosition;

/**
 * Two slow vessels seen close together at one moment. {@code mmsiA < mmsiB}, so both vessels'
 * reports produce the same pair key. An "mmsi" here is the vessel's identity: its MMSI, or a
 * {@code radar:} identity for a coastal radar target without AIS.
 */
public record Contact(String mmsiA, String mmsiB, long timeMillis, double lat, double lon, double distanceMeters,
                      Integer shipTypeA, Integer shipTypeB, Double lengthA, Double lengthB) {

    public static Contact of(AisPosition p, AisPosition q, double distance) {
        boolean pFirst = p.mmsi().compareTo(q.mmsi()) < 0;
        AisPosition a = pFirst ? p : q;
        AisPosition b = pFirst ? q : p;
        return new Contact(a.mmsi(), b.mmsi(), Math.max(p.timestamp().toEpochMilli(), q.timestamp().toEpochMilli()),
                (p.lat() + q.lat()) / 2, (p.lon() + q.lon()) / 2, distance, a.shipType(), b.shipType(),
                a.lengthM(), b.lengthM());
    }

    public String pairKey() {
        return mmsiA + "|" + mmsiB;
    }
}
