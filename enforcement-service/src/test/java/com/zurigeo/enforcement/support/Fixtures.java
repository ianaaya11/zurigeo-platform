package com.zurigeo.enforcement.support;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.zurigeo.enforcement.common.Geo;
import com.zurigeo.enforcement.zone.Zone;
import com.zurigeo.enforcement.zone.ZoneStatus;
import com.zurigeo.enforcement.zone.ZoneType;
import com.zurigeo.events.DetectionEvent;
import com.zurigeo.events.Domains;
import com.zurigeo.events.VesselInfo;

/** Test data builders. Geometry is irrelevant to unit tests (screening receives covering zones). */
public final class Fixtures {

    public static final LocalDate DAY = LocalDate.of(2026, 11, 20);

    private Fixtures() {}

    /** GeoJSON Polygon for an axis-aligned box. */
    public static Map<String, Object> box(double lon1, double lat1, double lon2, double lat2) {
        return Map.of("type", "Polygon", "coordinates", List.of(List.of(
                List.of(lon1, lat1), List.of(lon2, lat1), List.of(lon2, lat2), List.of(lon1, lat2), List.of(lon1, lat1))));
    }

    public static Zone zone(String code, ZoneType type, ZoneStatus status, LocalDate from, LocalDate to) {
        return new Zone(code, code + " name", type, type == ZoneType.MINING_LICENCE ? "Holder Ltd" : null, null,
                status, from, to, Geo.multiPolygonFromGeoJson(box(0, 0, 1, 1)));
    }

    public static Zone active(String code, ZoneType type) {
        return zone(code, type, ZoneStatus.ACTIVE, DAY.minusYears(5), null);
    }

    public static DetectionEvent mining(String id, double lat, double lon, double areaKm2, double confidence) {
        return new DetectionEvent(id, "sweep-1", Domains.MINING, Instant.parse("2026-11-21T10:00:00Z"),
                DAY.minusDays(14), DAY, lat, lon, areaKm2, "Western", "Tarkwa-Nsuaem", "BARE_SOIL", confidence, null);
    }

    public static DetectionEvent vessel(String id, double lat, double lon, VesselInfo v) {
        return new DetectionEvent(id, "gfw-1", Domains.FISHING, Instant.parse("2026-11-21T10:00:00Z"),
                DAY, DAY, lat, lon, 0, null, null, "SAR_VESSEL", 0.9, v);
    }

    public static VesselInfo dark(double lengthM) {
        return new VesselInfo(null, false, lengthM, null, "GFW_SAR");
    }

    /** A vessel's AIS track showing {@code minutes} at fishing speed. */
    public static VesselInfo loitering(String mmsi, Integer shipType, Boolean licensed, int minutes) {
        return loitering(mmsi, shipType, licensed, minutes, null);
    }

    public static VesselInfo loitering(String mmsi, Integer shipType, Boolean licensed, int minutes, String pattern) {
        return new VesselInfo(mmsi, true, null, licensed, "AIS", shipType, 1.6, minutes, pattern, null, null);
    }

    /** Two vessels alongside each other at sea for {@code minutes}; {@code mmsi} is the primary vessel. */
    public static VesselInfo encounter(String mmsi, Integer shipType, Boolean licensed, String partner,
                                       Integer partnerType, int minutes) {
        return new VesselInfo(mmsi, true, null, licensed, "AIS", shipType, null, minutes, null, partner, partnerType);
    }

    /** A large radar target with {@code canoes} small craft next to it in the same image. */
    public static VesselInfo alongside(String mmsi, Boolean aisMatched, Boolean licensed, int canoes) {
        return new VesselInfo(mmsi, aisMatched, 48.0, licensed, "CLIENT_SAR", null, null, null, null, null, null,
                canoes, null, null, null);
    }

    /** A coastal radar target with no AIS, seen live. */
    public static VesselInfo radarTarget(String track, Double lengthM) {
        return new VesselInfo(null, false, lengthM, null, "COASTAL_RADAR", null, 8.0, null, null, null, null, null,
                track, null, null);
    }

    /** A coastal radar target with no AIS, loitering. */
    public static VesselInfo radarLoitering(String track, Double lengthM, int minutes, String pattern) {
        return new VesselInfo(null, false, lengthM, null, "COASTAL_RADAR", null, 2.0, minutes, pattern, null, null,
                null, track, null, null);
    }

    /** An AIS vessel with a coastal radar target (no AIS) alongside it for {@code minutes}. */
    public static VesselInfo radarAlongside(String mmsi, Integer shipType, Boolean licensed, String track,
                                            Double trackLengthM, int minutes) {
        return new VesselInfo(mmsi, true, null, licensed, "AIS+COASTAL_RADAR", shipType, null, minutes, null, null,
                null, null, null, track, trackLengthM);
    }

    /** Two coastal radar targets, neither with AIS, alongside each other. */
    public static VesselInfo radarPair(String track, Double lengthM, String partnerTrack, Double partnerLengthM) {
        return new VesselInfo(null, false, lengthM, null, "COASTAL_RADAR", null, null, 150, null, null, null, null,
                track, partnerTrack, partnerLengthM);
    }

    public static VesselInfo unknownAis(Double lengthM) {
        return new VesselInfo(null, null, lengthM, null, "CLIENT_SAR");
    }

    public static VesselInfo ais(String mmsi, Boolean licensed) {
        return new VesselInfo(mmsi, true, 45.0, licensed, "AIS");
    }
}
