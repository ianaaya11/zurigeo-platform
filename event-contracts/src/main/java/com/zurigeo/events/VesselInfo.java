package com.zurigeo.events;

/**
 * Vessel evidence attached to a FISHING detection. Every field is nullable: "unknown" is a real
 * answer for satellite data and must not be confused with "false".
 *
 * @param mmsi          AIS identity, when the detection was matched to a broadcast
 * @param aisMatched    false = no AIS broadcast matched the detection (a "dark vessel" candidate)
 * @param lengthM       estimated length in metres (radar/optical estimate)
 * @param licensed      result of the licensed-vessel register lookup; null when not looked up / unmatched
 * @param source        e.g. GFW_SAR, GFW_SENTINEL2, CLIENT_SAR, AIS
 * @param shipType      AIS ship-type code the vessel DECLARES (30 = fishing); self-reported, so a
 *                      mismatch with behaviour is itself evidence
 * @param speedKnots    reported speed (average over the stretch, for loitering)
 * @param loiterMinutes set for AIS_LOITERING detections: time spent at fishing speed
 */
public record VesselInfo(String mmsi, Boolean aisMatched, Double lengthM, Boolean licensed, String source,
                         Integer shipType, Double speedKnots, Integer loiterMinutes) {

    public static final int SHIP_TYPE_FISHING = 30;

    /** Convenience for satellite detections, which carry no behaviour fields. */
    public VesselInfo(String mmsi, Boolean aisMatched, Double lengthM, Boolean licensed, String source) {
        this(mmsi, aisMatched, lengthM, licensed, source, null, null, null);
    }

    public boolean isDark() {
        return Boolean.FALSE.equals(aisMatched);
    }

    public boolean isLoitering() {
        return loiterMinutes != null;
    }

    public boolean declaresFishing() {
        return shipType != null && shipType == SHIP_TYPE_FISHING;
    }
}
