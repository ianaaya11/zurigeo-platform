package com.zurigeo.vessel.correlation;

/**
 * An ongoing meeting between two vessels. Immutable; each contact produces a new state. Contacts may
 * arrive out of order (they come from different upstream tasks), so start and end only ever widen.
 */
public record EncounterState(long startMillis, long lastMillis, int contacts, double sumLat, double sumLon,
                             double closestMeters, Integer shipTypeA, Integer shipTypeB, boolean emitted) {

    public static EncounterState start(Contact c) {
        return new EncounterState(c.timeMillis(), c.timeMillis(), 1, c.lat(), c.lon(), c.distanceMeters(),
                c.shipTypeA(), c.shipTypeB(), false);
    }

    public EncounterState add(Contact c) {
        return new EncounterState(Math.min(startMillis, c.timeMillis()), Math.max(lastMillis, c.timeMillis()),
                contacts + 1, sumLat + c.lat(), sumLon + c.lon(),
                Math.min(closestMeters, c.distanceMeters()),
                c.shipTypeA() != null ? c.shipTypeA() : shipTypeA,
                c.shipTypeB() != null ? c.shipTypeB() : shipTypeB, emitted);
    }

    public EncounterState markEmitted() {
        return new EncounterState(startMillis, lastMillis, contacts, sumLat, sumLon, closestMeters, shipTypeA,
                shipTypeB, true);
    }

    /** The same moment already counted (each vessel's report can produce it). */
    public boolean alreadyHas(Contact c) {
        return c.timeMillis() == startMillis || c.timeMillis() == lastMillis;
    }

    public long durationMillis() {
        return lastMillis - startMillis;
    }

    public double centroidLat() {
        return sumLat / contacts;
    }

    public double centroidLon() {
        return sumLon / contacts;
    }
}
