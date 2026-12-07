package com.zurigeo.vessel.correlation;

import com.zurigeo.events.AisPosition;
import com.zurigeo.events.VesselInfo;
import com.zurigeo.vessel.VesselTrackingProperties.Track;

/**
 * A vessel's current stretch at fishing speed, plus the shape of its track. Immutable; each report
 * produces a new state.
 *
 * <p>Shape is measured on "legs": the track only advances once the vessel is {@code minLegMeters}
 * from the previous leg end (the anchor), so GPS jitter on a stationary vessel adds neither path
 * length nor turns. A turn is a heading change of at least {@code turnDegrees} between two legs.
 *
 * <p>The shape fields are boxed on purpose: this record is persisted in a state store, and state
 * written before they existed must still load after an upgrade. Missing coordinates mean "not
 * measured yet", and the next report seeds them; a primitive would silently read as 0°N 0°E.
 */
public record LoiterState(long startMillis, long lastMillis, int reports, double sumLat, double sumLon,
                          double sumSpeed, Integer shipType, boolean emitted,
                          Double firstLat, Double firstLon, Double anchorLat, Double anchorLon,
                          Double pathMeters, Double lastBearing, Integer turns, Double lengthM) {

    public LoiterState {
        pathMeters = pathMeters == null ? 0.0 : pathMeters;
        turns = turns == null ? 0 : turns;
    }

    public static LoiterState start(AisPosition a) {
        long t = a.timestamp().toEpochMilli();
        return new LoiterState(t, t, 1, a.lat(), a.lon(), a.speedKnots(), a.shipType(), false,
                a.lat(), a.lon(), a.lat(), a.lon(), 0.0, null, 0, a.lengthM());
    }

    public LoiterState add(AisPosition a, Track track) {
        if (anchorLat == null || anchorLon == null) {           // state from before shape tracking: start measuring here
            return new LoiterState(startMillis, lastMillis, reports, sumLat, sumLon, sumSpeed, shipType, emitted,
                    a.lat(), a.lon(), a.lat(), a.lon(), 0.0, null, 0, lengthM).add(a, track);
        }
        double anchorLat = this.anchorLat;
        double anchorLon = this.anchorLon;
        double path = pathMeters;
        Double bearing = lastBearing;
        int turnCount = turns;
        double leg = GeoCells.distanceMeters(anchorLat, anchorLon, a.lat(), a.lon());
        if (leg >= track.minLegMeters()) {
            double b = GeoCells.bearingDegrees(anchorLat, anchorLon, a.lat(), a.lon());
            if (bearing != null && GeoCells.headingChange(bearing, b) >= track.turnDegrees()) {
                turnCount++;
            }
            path += leg;
            bearing = b;
            anchorLat = a.lat();
            anchorLon = a.lon();
        }
        return new LoiterState(startMillis, a.timestamp().toEpochMilli(), reports + 1, sumLat + a.lat(),
                sumLon + a.lon(), sumSpeed + a.speedKnots(), a.shipType() != null ? a.shipType() : shipType, emitted,
                firstLat, firstLon, anchorLat, anchorLon, path, bearing, turnCount,
                a.lengthM() != null ? a.lengthM() : lengthM);
    }

    public LoiterState markEmitted() {
        return new LoiterState(startMillis, lastMillis, reports, sumLat, sumLon, sumSpeed, shipType, true,
                firstLat, firstLon, anchorLat, anchorLon, pathMeters, lastBearing, turns, lengthM);
    }

    /**
     * STATIONARY when the track covers less than {@code stationaryMeters}; MANOEUVRING when it turns
     * repeatedly or ends up much closer to its start than the distance travelled (zig-zags, circles);
     * otherwise STRAIGHT.
     */
    public String pattern(Track track) {
        if (firstLat == null || anchorLat == null) {
            return null;
        }
        if (pathMeters < track.stationaryMeters()) {
            return VesselInfo.PATTERN_STATIONARY;
        }
        double net = GeoCells.distanceMeters(firstLat, firstLon, anchorLat, anchorLon);
        if (turns >= track.minTurns() || net < pathMeters * track.maxStraightness()) {
            return VesselInfo.PATTERN_MANOEUVRING;
        }
        return VesselInfo.PATTERN_STRAIGHT;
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
