package com.zurigeo.events;

import java.time.Instant;

/**
 * One position update of a coastal (shore-based) radar track. Unlike a satellite image this is
 * continuous: a station follows each target and reports it every few seconds, including canoes and
 * other boats that carry no AIS.
 *
 * @param stationId  radar station, e.g. GH-TAKORADI; track ids are only unique per station
 * @param trackId    the station's id for this target, stable while the station holds the track
 * @param lengthM    estimated size, when the station provides one
 * @param mmsi       set when the station already fused this track with AIS (most vessel-traffic
 *                   systems do); null for a radar-only track, which vessel-tracking-service then
 *                   checks against AIS itself
 */
public record RadarTrackPoint(
        String stationId,
        String trackId,
        Instant timestamp,
        double lat,
        double lon,
        Double speedKnots,
        Double courseDeg,
        Double lengthM,
        String mmsi) {

    /** Identity prefix for radar-only targets inside vessel-tracking-service (never a real MMSI). */
    public static final String RADAR_ID_PREFIX = "radar:";

    public String identity() {
        return RADAR_ID_PREFIX + stationId + "/" + trackId;
    }

    public static boolean isRadarIdentity(String id) {
        return id != null && id.startsWith(RADAR_ID_PREFIX);
    }

    /** "radar:GH-TAKORADI/T-118" -> "GH-TAKORADI/T-118". */
    public static String trackOf(String identity) {
        return identity.substring(RADAR_ID_PREFIX.length());
    }
}
