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
        Optional<Zone> port = first(inForce, ZoneType.PORT_AREA);
        String vessel = describe(v);

        if (v.isEncounter()) {
            if (port.isPresent()) {
                return Verdict.noAlert(Outcome.NOT_FLAGGED, port.get(),
                        "Vessels alongside inside port/anchorage area " + port.get().getName());
            }
            return encounter(d, v, iez.or(() -> mpa), eez.orElse(inForce.getFirst()));
        }

        if (v.hasSmallCraftAlongside()) {
            if (port.isPresent()) {
                return Verdict.noAlert(Outcome.NOT_FLAGGED, port.get(),
                        "Small craft alongside inside port/anchorage area " + port.get().getName());
            }
            return smallCraftAlongside(d, v, iez.or(() -> mpa).orElse(eez.orElse(inForce.getFirst())), vessel);
        }

        if (v.isLoitering()) {
            if (port.isPresent()) {
                return Verdict.noAlert(Outcome.NOT_FLAGGED, port.get(),
                        "Loitering inside port/anchorage area " + port.get().getName());
            }
            Optional<Zone> restrictedZone = iez.or(() -> mpa);
            if (v.isRadarOnly() && isSmallCraft(v) && mpa.isEmpty() && iez.isPresent()) {
                return Verdict.noAlert(Outcome.NOT_FLAGGED, iez.get(),
                        "Canoe-sized radar target working in the IEZ, which is reserved for canoes");
            }
            if (restrictedZone.isPresent()) {
                return loitering(d, v, restrictedZone.get(), vessel);
            }
            // Open EEZ: loitering is normal for licensed fishing; fall through to the licence check.
        }

        if (v.isDark() && isSmallCraft(v)) {
            // Canoes carry no AIS, and the IEZ is reserved for them: "no AIS match" is expected here.
            if (mpa.isPresent()) {
                return flag(d, AlertType.DARK_VESSEL_MPA, Severity.HIGH, mpa.get(),
                        "%s inside marine protected area %s on %s".formatted(vessel, mpa.get().getName(), window(d)));
            }
            if (closed.isPresent()) {
                return closedSeason(d, closed.get(), vessel);
            }
            return Verdict.noAlert(Outcome.NOT_FLAGGED, iez.or(() -> eez).orElse(inForce.getFirst()),
                    "Small craft (canoe size) with no AIS match: canoes don't carry AIS, so this alone is no lead");
        }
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

    /**
     * Any vessel spending hours at fishing speed in the IEZ or an MPA. HIGH when we know it is a
     * fishing vessel (declared, or on the register) or its track zig-zags or circles like one; MEDIUM
     * when it declares something else and doesn't manoeuvre: the declared type is self-reported, so
     * the mismatch is itself worth a look. Keyed per vessel, so a repeat loiterer escalates instead of
     * opening a new alert each time.
     */
    private Verdict loitering(DetectionEvent d, VesselInfo v, Zone zone, String vessel) {
        boolean knownFishing = v.declaresFishing() || v.licensed() != null;
        boolean largeWithoutAis = v.isRadarOnly() && v.lengthM() != null && v.lengthM() >= props.industrialLengthM();
        Severity severity = knownFishing || v.movesLikeFishing() || largeWithoutAis ? Severity.HIGH : Severity.MEDIUM;
        String speed = v.speedKnots() == null ? "" : String.format(Locale.ROOT, ", average %.1f kn", v.speedKnots());
        String message = "%s (%s%s) spent %s at fishing speed%s%s inside %s (%s), %s"
                .formatted(vessel, v.isRadarOnly() ? "no AIS" : "declared " + declaredType(v.shipType()), licence(v),
                        hours(v.loiterMinutes()), speed, track(v.trackPattern()), zone.getName(), zone.getCode(),
                        window(d));
        String key = v.isRadarOnly()
                ? "%s:%s:TRACK:%s".formatted(Domain.FISHING, AlertType.LOITERING_RESTRICTED, v.trackId())
                : "%s:%s:MMSI:%s".formatted(Domain.FISHING, AlertType.LOITERING_RESTRICTED,
                        v.mmsi() == null ? "unknown" : v.mmsi());
        return new Verdict(Outcome.FLAGGED, AlertType.LOITERING_RESTRICTED, severity, key, zone, message);
    }

    /**
     * Two vessels alongside each other at sea for hours: catch, fuel or crew may be changing hands.
     * HIGH when a fishing vessel is involved (anywhere in the EEZ); MEDIUM for two non-fishing
     * vessels in the IEZ or an MPA; not flagged for two non-fishing vessels in the open EEZ, where
     * ship-to-ship transfers (bunkering) are routine. Keyed per vessel pair.
     */
    private Verdict encounter(DetectionEvent d, VesselInfo v, Optional<Zone> restricted, Zone eezOrFirst) {
        Zone zone = restricted.orElse(eezOrFirst);
        String together = "%s and %s stayed alongside each other for %s at drifting speed inside %s (%s), %s"
                .formatted(party(v.mmsi(), v.trackId(), v.shipType(), v.lengthM(), licence(v)),
                        party(v.partnerMmsi(), v.partnerTrackId(), v.partnerShipType(), v.partnerLengthM(), ""),
                        hours(v.loiterMinutes()), zone.getName(), zone.getCode(), window(d));
        String pairKey = "%s:%s:PAIR:%s".formatted(Domain.FISHING, AlertType.ENCOUNTER_AT_SEA, pair(v));

        if (v.partnerIsRadarOnly()) {
            // Coastal radar: the partner broadcasts no AIS. The primary is an AIS vessel unless both are radar-only.
            boolean partnerCanoe = isSmall(v.partnerLengthM());
            if (v.isRadarOnly()) {
                if (partnerCanoe && isSmall(v.lengthM())) {
                    return Verdict.noAlert(Outcome.NOT_FLAGGED, zone, together + ": canoes working together");
                }
                return new Verdict(Outcome.FLAGGED, AlertType.ENCOUNTER_AT_SEA, Severity.MEDIUM, pairKey, zone,
                        together + ": vessels without AIS meeting at sea");
            }
            boolean aisFishing = v.declaresFishing() || v.licensed() != null;
            if (partnerCanoe && aisFishing) {
                String key = "%s:%s:MMSI:%s".formatted(Domain.FISHING, AlertType.SAIKO_SUSPECTED, v.mmsi());
                return new Verdict(Outcome.FLAGGED, AlertType.SAIKO_SUSPECTED, Severity.HIGH, key, zone,
                        together + ": possible transfer of catch to canoes at sea (saiko)");
            }
            if (!partnerCanoe) {
                return new Verdict(Outcome.FLAGGED, AlertType.ENCOUNTER_AT_SEA,
                        aisFishing ? Severity.HIGH : Severity.MEDIUM, pairKey, zone,
                        together + ": possible at-sea transshipment with a vessel showing no AIS");
            }
            // A canoe alongside a non-fishing ship (trading, supplies): judged like two non-fishing vessels.
        }
        boolean fishingInvolved = v.declaresFishing() || v.partnerDeclaresFishing() || v.licensed() != null;
        if (!fishingInvolved && restricted.isEmpty()) {
            return Verdict.noAlert(Outcome.NOT_FLAGGED, zone, together + ": no fishing vessel involved");
        }
        return new Verdict(Outcome.FLAGGED, AlertType.ENCOUNTER_AT_SEA,
                fishingInvolved ? Severity.HIGH : Severity.MEDIUM, pairKey, zone,
                together + ": possible at-sea transshipment");
    }

    /** "MMSI 627000500 (declared fishing, not licensed)" or "radar track GH-TAK/T-118 (~9 m, no AIS)". */
    private static String party(String mmsi, String trackId, Integer shipType, Double lengthM, String licence) {
        if (mmsi == null && trackId != null) {
            String size = lengthM == null ? "" : String.format(Locale.ROOT, "~%.0f m, ", lengthM);
            return "radar track %s (%sno AIS)".formatted(trackId, size);
        }
        return "MMSI %s (declared %s%s)".formatted(mmsi, declaredType(shipType), licence);
    }

    /** Both identities, in a fixed order, so either vessel being primary gives the same alert. */
    private static String pair(VesselInfo v) {
        String a = v.mmsi() != null ? v.mmsi() : "radar:" + v.trackId();
        String b = v.partnerMmsi() != null ? v.partnerMmsi() : "radar:" + v.partnerTrackId();
        return a.compareTo(b) < 0 ? a + "|" + b : b + "|" + a;
    }

    private boolean isSmall(Double lengthM) {
        return lengthM != null && lengthM < props.smallCraftMaxLengthM();
    }

    /**
     * Small craft alongside a large vessel in one image: catch may be passing to canoes at sea (saiko),
     * which AIS can't show because canoes don't broadcast. HIGH when the large vessel is a known fishing
     * vessel (on the register or declared fishing) or has no AIS match; MEDIUM when it is AIS-visible but
     * not known to fish (canoes also come alongside cargo ships to trade). Keyed per vessel when it is
     * identified, so a repeat offender escalates.
     */
    private Verdict smallCraftAlongside(DetectionEvent d, VesselInfo v, Zone zone, String vessel) {
        boolean knownFishing = v.licensed() != null;
        Severity severity = knownFishing || v.isDark() ? Severity.HIGH : Severity.MEDIUM;
        String evidence = v.isDark() ? " and no AIS match"
                : Boolean.FALSE.equals(v.licensed()) ? ", a fishing vessel not on the licensed-vessel register"
                : Boolean.TRUE.equals(v.licensed()) ? ", a licensed fishing vessel"
                : "";
        int n = v.smallCraftAlongside();
        String message = "%s%s, with %d small craft alongside in the same image, inside %s (%s), %s: possible "
                + "transfer of catch to canoes at sea (saiko)";
        message = message.formatted(vessel, evidence, n, zone.getName(), zone.getCode(), window(d));
        String key = v.mmsi() == null ? alertKey(AlertType.SAIKO_SUSPECTED, d.lat(), d.lon())
                : "%s:%s:MMSI:%s".formatted(Domain.FISHING, AlertType.SAIKO_SUSPECTED, v.mmsi());
        return new Verdict(Outcome.FLAGGED, AlertType.SAIKO_SUSPECTED, severity, key, zone, message);
    }

    private boolean isSmallCraft(VesselInfo v) {
        return v.lengthM() != null && v.lengthM() < props.smallCraftMaxLengthM();
    }

    private static String track(String pattern) {
        if (VesselInfo.PATTERN_MANOEUVRING.equals(pattern)) {
            return ", zig-zagging or circling like a fishing vessel";
        }
        if (VesselInfo.PATTERN_STATIONARY.equals(pattern)) {
            return ", holding position";
        }
        if (VesselInfo.PATTERN_STRAIGHT.equals(pattern)) {
            return ", in a straight line";
        }
        return "";
    }

    private static String declaredType(Integer code) {
        if (code == null) {
            return "type unknown";
        }
        if (code == VesselInfo.SHIP_TYPE_FISHING) {
            return "fishing";
        }
        if (code >= 70 && code <= 79) {
            return "cargo";
        }
        if (code >= 80 && code <= 89) {
            return "tanker";
        }
        if (code >= 60 && code <= 69) {
            return "passenger";
        }
        if (code == 52) {
            return "tug";
        }
        return "type " + code;
    }

    private static String licence(VesselInfo v) {
        if (v.licensed() == null) {
            return "";
        }
        return v.licensed() ? ", licensed" : ", not licensed";
    }

    private static String hours(Integer minutes) {
        return minutes >= 120 ? String.format(Locale.ROOT, "%.1f h", minutes / 60.0) : minutes + " min";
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
                : source.equals("COASTAL_RADAR") ? "Vessel tracked by coastal radar"
                : source.startsWith("AIS") ? "Vessel"
                : "Vessel detected";
        StringBuilder sb = new StringBuilder(how);
        if (v.lengthM() != null) {
            sb.append(String.format(Locale.ROOT, " (~%.0f m)", v.lengthM()));
        }
        if (v.mmsi() != null) {
            sb.append(" MMSI ").append(v.mmsi());
        }
        if (v.trackId() != null) {
            sb.append(" (track ").append(v.trackId()).append(")");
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
