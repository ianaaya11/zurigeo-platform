package com.zurigeo.vessel;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param cellDegrees          grid used to co-locate detections and AIS on one partition (~11 km at 0.1°).
 *                             Must exceed the furthest a vessel can move within {@code matchWindow}.
 * @param matchWindow          an AIS report within this much time of the image can match it
 * @param baseToleranceMeters  position error allowed for a stationary vessel (radar + AIS GPS error)
 * @param maxLengthRatio       when both the image and AIS give a length, a larger ratio between them rules
 *                             the match out (a 9 m canoe next to a 52 m trawler must not take its MMSI).
 *                             Generous, because radar length estimates are rough
 * @param defaultSpeedKnots    assumed speed when an AIS report has none
 * @param maxSpeedKnots        upper bound used to size the border fan-out
 * @param maxWait              how long to wait for the AIS feed to catch up before emitting
 *                             "AIS status unknown" instead of guessing "dark"
 * @param aisRetention         how much AIS history to keep (GFW radar arrives ~5 days late)
 * @param punctuateInterval    how often pending detections are re-checked
 * @param partitions           partitions for the by-cell repartition topic
 * @param loiterMaxSpeedKnots  at or below this an AIS report counts as "fishing speed" (trawling is ~2-5 kn)
 * @param loiterMinDuration    a slow stretch this long becomes a loitering detection
 * @param loiterMaxGap         a reporting gap longer than this breaks the stretch
 * @param loiterMinReports     minimum AIS reports in the stretch (guards against two lonely pings)
 * @param track                how a loitering track's shape is classified
 * @param encounter            when two vessels count as meeting at sea
 * @param smallCraft           small boats next to a large vessel in one image (saiko)
 * @param coastalRadar         how coastal radar tracks are told apart from AIS-carrying vessels
 */
@ConfigurationProperties("zurigeo.vessel")
public record VesselTrackingProperties(
        @DefaultValue("0.1") double cellDegrees,
        @DefaultValue("10m") Duration matchWindow,
        @DefaultValue("500") double baseToleranceMeters,
        @DefaultValue("2.0") double maxLengthRatio,
        @DefaultValue("10") double defaultSpeedKnots,
        @DefaultValue("25") double maxSpeedKnots,
        @DefaultValue("30m") Duration maxWait,
        @DefaultValue("7d") Duration aisRetention,
        @DefaultValue("5s") Duration punctuateInterval,
        @DefaultValue("3") int partitions,
        @DefaultValue("5") double loiterMaxSpeedKnots,
        @DefaultValue("2h") Duration loiterMinDuration,
        @DefaultValue("30m") Duration loiterMaxGap,
        @DefaultValue("4") int loiterMinReports,
        @DefaultValue Track track,
        @DefaultValue Encounter encounter,
        @DefaultValue SmallCraft smallCraft,
        @DefaultValue CoastalRadar coastalRadar) {

    public VesselTrackingProperties {
        double maxTravelMeters = baseToleranceMeters + knotsToMps(maxSpeedKnots) * matchWindow.toSeconds();
        if (cellDegrees * 111_000 < maxTravelMeters) {
            throw new IllegalStateException("zurigeo.vessel.cell-degrees is too small for the match window: a vessel "
                    + "could move further than one cell (%.0f m) between AIS report and image".formatted(maxTravelMeters));
        }
        if (aisRetention.compareTo(matchWindow.multipliedBy(2)) < 0) {
            throw new IllegalStateException("zurigeo.vessel.ais-retention must cover the match window");
        }
        // Radar tracks are checked against the AIS on the by-cell stream, which reaches borderMarginMeters
        // into neighbour cells.
        double associationReach = coastalRadar.associationMeters()
                + knotsToMps(maxSpeedKnots) * coastalRadar.associationSkew().toSeconds();
        if (associationReach > baseToleranceMeters + knotsToMps(maxSpeedKnots) * matchWindow.toSeconds()) {
            throw new IllegalStateException("zurigeo.vessel.coastal-radar association reach exceeds the AIS border fan-out");
        }
    }

    /**
     * @param minLegMeters     movement shorter than this from the last leg end is treated as GPS jitter
     * @param turnDegrees      heading change between two legs that counts as a turn
     * @param minTurns         this many turns make a track MANOEUVRING
     * @param maxStraightness  net displacement below this fraction of the path also makes it MANOEUVRING
     * @param stationaryMeters a track shorter than this is STATIONARY
     */
    public record Track(
            @DefaultValue("200") double minLegMeters,
            @DefaultValue("60") double turnDegrees,
            @DefaultValue("2") int minTurns,
            @DefaultValue("0.5") double maxStraightness,
            @DefaultValue("1000") double stationaryMeters) {

        public static Track defaults() {
            return new Track(200, 60, 2, 0.5, 1000);
        }
    }

    /**
     * Coastal radar also sees vessels that broadcast AIS. A track the station did not fuse with AIS
     * itself is compared with nearby AIS over its first {@code decidePoints} updates: if at least
     * {@code associateMinMatches} sat on the same AIS vessel, it is that vessel's own echo and is
     * dropped; otherwise it is an independent target with its own identity. Deciding from the START of
     * the track matters: a canoe that later ties up alongside a trawler must stay a separate vessel.
     *
     * @param associationMeters    a radar point this close to an AIS report (plus travel in between) matches it
     * @param associationSkew      AIS reports at most this far apart in time from the radar point are compared
     * @param decidePoints         updates used to decide; earlier ones are not passed on (seconds of data)
     * @param associateMinMatches  matches with one MMSI among them that make the track that vessel's echo
     * @param targetReportInterval an independent target that isn't canoe-sized is reported this often
     */
    public record CoastalRadar(
            @DefaultValue("150") double associationMeters,
            @DefaultValue("3m") Duration associationSkew,
            @DefaultValue("5") int decidePoints,
            @DefaultValue("3") int associateMinMatches,
            @DefaultValue("30m") Duration targetReportInterval) {

        public CoastalRadar {
            if (associateMinMatches > decidePoints) {
                throw new IllegalStateException("zurigeo.vessel.coastal-radar.associate-min-matches exceeds decide-points");
            }
        }

        public static CoastalRadar defaults() {
            return new CoastalRadar(150, Duration.ofMinutes(3), 5, 3, Duration.ofMinutes(30));
        }
    }

    /**
     * Small craft alongside a large vessel in one image: catch being passed to canoes (saiko), which no
     * AIS-based rule can see because canoes don't broadcast. Needs a source that resolves small boats
     * (high-resolution radar or optical); Sentinel-1 misses most of them.
     *
     * @param maxLengthM      a target shorter than this is small craft (canoe size)
     * @param largeMinLengthM a target at least this long is a possible mother vessel
     * @param alongsideMeters small craft within this distance of the large target count as alongside
     * @param settle          wait this long (wall clock) for the rest of the pass before counting
     */
    public record SmallCraft(
            @DefaultValue("15") double maxLengthM,
            @DefaultValue("20") double largeMinLengthM,
            @DefaultValue("200") double alongsideMeters,
            @DefaultValue("1m") Duration settle) {

        public SmallCraft {
            if (maxLengthM > largeMinLengthM) {
                throw new IllegalStateException("zurigeo.vessel.small-craft: max-length-m must not exceed large-min-length-m");
            }
        }

        public static SmallCraft defaults() {
            return new SmallCraft(15, 20, 200, Duration.ofMinutes(1));
        }

        public boolean isSmall(Double lengthM) {
            return lengthM != null && lengthM < maxLengthM;
        }

        public boolean isLarge(Double lengthM) {
            return lengthM != null && lengthM >= largeMinLengthM;
        }
    }

    /**
     * Two vessels meeting at sea (possible transshipment): both slow, close together, for a long time.
     *
     * @param maxDistanceMeters within this distance of each other
     * @param maxSpeedKnots     both at or below this speed (drifting or holding alongside)
     * @param maxSkew           the two AIS reports compared may be at most this far apart in time
     * @param minDuration       contact sustained this long becomes an encounter detection
     * @param maxGap            no contact for longer than this ends the encounter
     * @param minContacts       minimum contacts in the encounter (guards against two lonely pings)
     */
    public record Encounter(
            @DefaultValue("500") double maxDistanceMeters,
            @DefaultValue("2") double maxSpeedKnots,
            @DefaultValue("10m") Duration maxSkew,
            @DefaultValue("2h") Duration minDuration,
            @DefaultValue("30m") Duration maxGap,
            @DefaultValue("4") int minContacts) {

        public static Encounter defaults() {
            return new Encounter(500, 2, Duration.ofMinutes(10), Duration.ofHours(2), Duration.ofMinutes(30), 4);
        }
    }

    public static VesselTrackingProperties defaults() {
        return new VesselTrackingProperties(0.1, Duration.ofMinutes(10), 500, 2.0, 10, 25, Duration.ofMinutes(30),
                Duration.ofDays(7), Duration.ofSeconds(5), 3, 5, Duration.ofHours(2), Duration.ofMinutes(30), 4,
                Track.defaults(), Encounter.defaults(), SmallCraft.defaults(),
                CoastalRadar.defaults());
    }

    public static double knotsToMps(double knots) {
        return knots * 1852.0 / 3600.0;
    }

    /** Furthest a matching AIS report can be from the image position, in metres. */
    public double borderMarginMeters() {
        return baseToleranceMeters + knotsToMps(maxSpeedKnots) * matchWindow.toSeconds();
    }
}
