package com.zurigeo.events;

/**
 * Vessel evidence attached to a FISHING detection. Every field is nullable: "unknown" is a real
 * answer for satellite data and must not be confused with "false".
 *
 * @param mmsi            AIS identity, when the detection was matched to a broadcast
 * @param aisMatched      false = no AIS broadcast matched the detection (a "dark vessel" candidate)
 * @param lengthM         estimated length in metres (radar/optical estimate)
 * @param licensed        result of the licensed-vessel register lookup; null when not looked up / unmatched
 * @param source          e.g. GFW_SAR, GFW_SENTINEL2, CLIENT_SAR, AIS
 * @param shipType        AIS ship-type code the vessel DECLARES (30 = fishing); self-reported, so a
 *                        mismatch with behaviour is itself evidence
 * @param speedKnots      reported speed (average over the stretch, for loitering)
 * @param loiterMinutes   time spent slow: alone for AIS_LOITERING, alongside {@code partnerMmsi} for AIS_ENCOUNTER
 * @param trackPattern    shape of a loitering track: one of the {@code PATTERN_*} constants
 * @param partnerMmsi     AIS_ENCOUNTER only: the other vessel in the meeting
 * @param partnerShipType AIS_ENCOUNTER only: the ship type the other vessel declares
 * @param smallCraftAlongside SMALL_CRAFT_ALONGSIDE only: small targets next to this vessel in the same image
 * @param trackId         coastal radar track (station/track) when the vessel has no MMSI: a radar-only target
 * @param partnerTrackId  AIS_ENCOUNTER only: the other vessel's radar track, when it has no MMSI
 * @param partnerLengthM  AIS_ENCOUNTER only: the other vessel's size, when known
 */
public record VesselInfo(String mmsi, Boolean aisMatched, Double lengthM, Boolean licensed, String source,
                         Integer shipType, Double speedKnots, Integer loiterMinutes, String trackPattern,
                         String partnerMmsi, Integer partnerShipType, Integer smallCraftAlongside,
                         String trackId, String partnerTrackId, Double partnerLengthM) {

    public static final int SHIP_TYPE_FISHING = 30;

    /** Barely moved: anchored, drifting, or holding position (also typical alongside another vessel). */
    public static final String PATTERN_STATIONARY = "STATIONARY";
    /** Zig-zags, turns or circles at low speed: how trawling and purse-seining look on AIS. */
    public static final String PATTERN_MANOEUVRING = "MANOEUVRING";
    /** Slow but in a straight line: transit at reduced speed. */
    public static final String PATTERN_STRAIGHT = "STRAIGHT";

    /** Convenience for satellite detections, which carry no behaviour fields. */
    public VesselInfo(String mmsi, Boolean aisMatched, Double lengthM, Boolean licensed, String source) {
        this(mmsi, aisMatched, lengthM, licensed, source, null, null, null, null, null, null, null, null, null, null);
    }

    /** Convenience for AIS behaviour detections (loitering, encounters). */
    public VesselInfo(String mmsi, Boolean aisMatched, Double lengthM, Boolean licensed, String source,
                      Integer shipType, Double speedKnots, Integer loiterMinutes, String trackPattern,
                      String partnerMmsi, Integer partnerShipType) {
        this(mmsi, aisMatched, lengthM, licensed, source, shipType, speedKnots, loiterMinutes, trackPattern,
                partnerMmsi, partnerShipType, null, null, null, null);
    }

    /** A vessel seen only by coastal radar: no MMSI, no AIS. */
    public boolean isRadarOnly() {
        return mmsi == null && trackId != null;
    }

    public boolean partnerIsRadarOnly() {
        return partnerMmsi == null && partnerTrackId != null;
    }

    public boolean hasSmallCraftAlongside() {
        return smallCraftAlongside != null && smallCraftAlongside > 0;
    }

    public boolean isDark() {
        return Boolean.FALSE.equals(aisMatched);
    }

    public boolean isEncounter() {
        return partnerMmsi != null || partnerTrackId != null;
    }

    public boolean isLoitering() {
        return loiterMinutes != null && !isEncounter();
    }

    public boolean declaresFishing() {
        return shipType != null && shipType == SHIP_TYPE_FISHING;
    }

    public boolean partnerDeclaresFishing() {
        return partnerShipType != null && partnerShipType == SHIP_TYPE_FISHING;
    }

    public boolean movesLikeFishing() {
        return PATTERN_MANOEUVRING.equals(trackPattern);
    }

    /** Same vessel evidence with the register lookup result filled in. */
    public VesselInfo withLicensed(Boolean licensed) {
        return new VesselInfo(mmsi, aisMatched, lengthM, licensed, source, shipType, speedKnots, loiterMinutes,
                trackPattern, partnerMmsi, partnerShipType, smallCraftAlongside, trackId, partnerTrackId, partnerLengthM);
    }
}
