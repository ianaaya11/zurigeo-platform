package com.zurigeo.events;

/**
 * Vessel evidence attached to a FISHING detection. Every field is nullable: "unknown" is a real
 * answer for satellite data and must not be confused with "false".
 *
 * @param mmsi        AIS identity, when the detection was matched to a broadcast
 * @param aisMatched  false = no AIS broadcast matched the detection (a "dark vessel" candidate)
 * @param lengthM     estimated length in metres (radar/optical estimate)
 * @param licensed    result of the licensed-vessel register lookup; null when not looked up / unmatched
 * @param source      e.g. GFW_SAR, GFW_SENTINEL2, AIS
 */
public record VesselInfo(String mmsi, Boolean aisMatched, Double lengthM, Boolean licensed, String source) {

    public boolean isDark() {
        return Boolean.FALSE.equals(aisMatched);
    }
}
