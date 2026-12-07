package com.zurigeo.enforcement.detection;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.springframework.stereotype.Component;

import com.zurigeo.enforcement.alert.AlertType;
import com.zurigeo.enforcement.alert.Severity;
import com.zurigeo.enforcement.common.Domain;
import com.zurigeo.enforcement.zone.Zone;
import com.zurigeo.enforcement.zone.ZoneType;
import com.zurigeo.events.DetectionEvent;
import com.zurigeo.events.VesselInfo;

/**
 * The enforcement rules, as a pure function of (detection, zones covering its location).
 * No I/O here, so every rule is unit-testable.
 *
 * <p>Wording matters: alerts describe SUSPECTED activity and the evidence ("no AIS match"), never
 * "illegal". People decide, the system produces leads.
 */
@Component
public class Screening {

    private final ScreeningProperties props;

    public Screening(ScreeningProperties props) {
        this.props = props;
    }

    public Verdict screen(DetectionEvent d, List<Zone> covering) {
        Domain domain = Domain.parse(d.domain());
        if (d.confidence() < props.minConfidence()) {
            return Verdict.noAlert(Outcome.LOW_CONFIDENCE, null,
                    "Confidence %.2f below threshold %.2f".formatted(d.confidence(), props.minConfidence()));
        }
        List<Zone> sameDomain = covering.stream().filter(z -> z.getDomain() == domain).toList();
        return switch (domain) {
            case MINING -> screenMining(d, sameDomain);
            case FISHING -> screenFishing(d, sameDomain);
        };
    }

    // ---- MINING: licences are permits ----------------------------------------------------------

    private Verdict screenMining(DetectionEvent d, List<Zone> zones) {
        List<Zone> licences = zones.stream().filter(z -> z.getType() == ZoneType.MINING_LICENCE).toList();
        Optional<Zone> inForce = licences.stream()
                .filter(z -> z.inForceDuring(d.imageryStart(), d.imageryEnd())).findFirst();
        if (inForce.isPresent()) {
            return Verdict.noAlert(Outcome.LICENSED, inForce.get(),
                    "Inside licence " + inForce.get().getCode() + " in force during the imagery window");
        }
        if (!licences.isEmpty()) {
            Zone lapsed = licences.getFirst();
            return flag(d, AlertType.EXPIRED_LICENCE, Severity.MEDIUM, lapsed,
                    "Suspected mining on licence %s (%s, %s) which was not in force during %s: %.3f km² of %s"
                            .formatted(lapsed.getCode(), lapsed.getHolder(), lapsed.getStatus(), window(d),
                                    d.areaKm2(), kind(d)));
        }
        Severity severity = d.areaKm2() >= props.miningHighAreaKm2() ? Severity.HIGH : Severity.MEDIUM;
        return flag(d, AlertType.UNLICENSED_MINING, severity, null,
                "Suspected unlicensed mining: %.3f km² of %s with no licence covering the site during %s"
                        .formatted(d.areaKm2(), kind(d), window(d)));
    }

    // ---- FISHING: zones are restrictions ------------------------------------------------------

    private Verdict screenFishing(DetectionEvent d, List<Zone> zones) {
        VesselInfo v = d.vessel();
        if (v == null) {
            throw new IllegalArgumentException("FISHING detection " + d.detectionId() + " has no vessel evidence");
        }
        List<Zone> inForce = zones.stream().filter(z -> z.inForceDuring(d.imageryStart(), d.imageryEnd())).toList();
        if (inForce.isEmpty()) {
            return Verdict.noAlert(Outcome.OUTSIDE_JURISDICTION, null, "Outside every screened zone");
        }
        Optional<Zone> iez = first(inForce, ZoneType.INSHORE_EXCLUSIVE_ZONE);
        Optional<Zone> mpa = first(inForce, ZoneType.MARINE_PROTECTED_AREA);
        Optional<Zone> closed = first(inForce, ZoneType.CLOSED_SEASON);
        Optional<Zone> eez = first(inForce, ZoneType.EEZ);
        String vessel = describe(v);

        if (v.isDark()) {
            if (iez.isPresent()) {
                return flag(d, AlertType.DARK_VESSEL_IEZ, Severity.HIGH, iez.get(),
                        "%s with no AIS match inside the Inshore Exclusive Zone (%s) on %s"
                                .formatted(vessel, iez.get().getCode(), window(d)));
            }
            if (mpa.isPresent()) {
                return flag(d, AlertType.DARK_VESSEL_MPA, Severity.HIGH, mpa.get(),
                        "%s with no AIS match inside marine protected area %s on %s"
                                .formatted(vessel, mpa.get().getName(), window(d)));
            }
            if (closed.isPresent()) {
                return closedSeason(d, closed.get(), vessel + " with no AIS match");
            }
            return flag(d, AlertType.DARK_VESSEL_EEZ, Severity.MEDIUM, eez.orElse(inForce.getFirst()),
                    "%s with no AIS match in Ghana's EEZ on %s".formatted(vessel, window(d)));
        }
        // No AIS data for this pass (coverage gap): not "dark", but a large hull in a restricted zone
        // is still worth a look. MEDIUM, because the evidence is weaker than a confirmed non-match.
        Optional<Zone> restricted = iez.or(() -> mpa);
        if (v.aisMatched() == null && restricted.isPresent()
                && v.lengthM() != null && v.lengthM() >= props.industrialLengthM()) {
            return flag(d, AlertType.AIS_UNKNOWN_RESTRICTED, Severity.MEDIUM, restricted.get(),
                    "%s inside %s; AIS status unknown (no AIS coverage for this pass) on %s"
                            .formatted(vessel, restricted.get().getName(), window(d)));
        }
        if (Boolean.FALSE.equals(v.licensed())) {
            return flag(d, AlertType.UNLICENSED_VESSEL, Severity.HIGH, iez.or(() -> mpa).orElse(inForce.getFirst()),
                    "%s broadcasting AIS but not on the licensed-vessel register, on %s".formatted(vessel, window(d)));
        }
        if (closed.isPresent()) {
            return closedSeason(d, closed.get(), vessel);
        }
        return Verdict.noAlert(Outcome.NOT_FLAGGED, eez.orElse(inForce.getFirst()),
                "AIS-matched vessel, no restriction applies");
    }

    private Verdict closedSeason(DetectionEvent d, Zone season, String vessel) {
        return flag(d, AlertType.CLOSED_SEASON_ACTIVITY, Severity.HIGH, season,
                "%s detected during closed season %s (%s to %s)"
                        .formatted(vessel, season.getName(), season.getValidFrom(), season.getValidTo()));
    }

    // ---- helpers --------------------------------------------------------------------------------

    private Verdict flag(DetectionEvent d, AlertType type, Severity severity, Zone zone, String message) {
        return new Verdict(Outcome.FLAGGED, type, severity, alertKey(type, d.lat(), d.lon()), zone, message);
    }

    /** Dedup key: one alert per (domain, type, grid cell). Floor keeps cells stable across the equator/meridian. */
    String alertKey(AlertType type, double lat, double lon) {
        double cell = type.domain() == Domain.MINING ? props.miningCellDegrees() : props.fishingCellDegrees();
        long row = (long) Math.floor(lat / cell);
        long col = (long) Math.floor(lon / cell);
        return "%s:%s:%s:%d:%d".formatted(type.domain(), type, cellLabel(cell), row, col);
    }

    private static String cellLabel(double cell) {
        return String.format(Locale.ROOT, "%.4f", cell);
    }

    private static Optional<Zone> first(List<Zone> zones, ZoneType type) {
        return zones.stream().filter(z -> z.getType() == type).findFirst();
    }

    private static String describe(VesselInfo v) {
        String source = v.source() == null ? "" : v.source().toUpperCase(Locale.ROOT);
        String how = source.endsWith("SAR") ? "Vessel detected by radar"              // GFW_SAR, CLIENT_SAR, ...
                : source.endsWith("SENTINEL2") || source.endsWith("OPTICAL") ? "Vessel detected by optical imagery"
                : source.equals("AIS") ? "Vessel"
                : "Vessel detected";
        StringBuilder sb = new StringBuilder(how);
        if (v.lengthM() != null) {
            sb.append(String.format(Locale.ROOT, " (~%.0f m)", v.lengthM()));
        }
        if (v.mmsi() != null) {
            sb.append(" MMSI ").append(v.mmsi());
        }
        return sb.toString();
    }

    private static String window(DetectionEvent d) {
        LocalDate s = d.imageryStart();
        LocalDate e = d.imageryEnd();
        return s.equals(e) ? s.toString() : s + " to " + e;
    }

    private static String kind(DetectionEvent d) {
        return d.kind().toLowerCase(Locale.ROOT).replace('_', ' ');
    }
}
