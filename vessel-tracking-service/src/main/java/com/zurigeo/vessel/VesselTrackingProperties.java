package com.zurigeo.vessel;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * @param cellDegrees          grid used to co-locate detections and AIS on one partition (~11 km at 0.1°).
 *                             Must exceed the furthest a vessel can move within {@code matchWindow}.
 * @param matchWindow          an AIS report within this much time of the image can match it
 * @param baseToleranceMeters  position error allowed for a stationary vessel (radar + AIS GPS error)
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
 */
@ConfigurationProperties("zurigeo.vessel")
public record VesselTrackingProperties(
        @DefaultValue("0.1") double cellDegrees,
        @DefaultValue("10m") Duration matchWindow,
        @DefaultValue("500") double baseToleranceMeters,
        @DefaultValue("10") double defaultSpeedKnots,
        @DefaultValue("25") double maxSpeedKnots,
        @DefaultValue("30m") Duration maxWait,
        @DefaultValue("7d") Duration aisRetention,
        @DefaultValue("5s") Duration punctuateInterval,
        @DefaultValue("3") int partitions,
        @DefaultValue("5") double loiterMaxSpeedKnots,
        @DefaultValue("2h") Duration loiterMinDuration,
        @DefaultValue("30m") Duration loiterMaxGap,
        @DefaultValue("4") int loiterMinReports) {

    public VesselTrackingProperties {
        double maxTravelMeters = baseToleranceMeters + knotsToMps(maxSpeedKnots) * matchWindow.toSeconds();
        if (cellDegrees * 111_000 < maxTravelMeters) {
            throw new IllegalStateException("zurigeo.vessel.cell-degrees is too small for the match window: a vessel "
                    + "could move further than one cell (%.0f m) between AIS report and image".formatted(maxTravelMeters));
        }
        if (aisRetention.compareTo(matchWindow.multipliedBy(2)) < 0) {
            throw new IllegalStateException("zurigeo.vessel.ais-retention must cover the match window");
        }
    }

    public static VesselTrackingProperties defaults() {
        return new VesselTrackingProperties(0.1, Duration.ofMinutes(10), 500, 10, 25, Duration.ofMinutes(30),
                Duration.ofDays(7), Duration.ofSeconds(5), 3, 5, Duration.ofHours(2), Duration.ofMinutes(30), 4);
    }

    public static double knotsToMps(double knots) {
        return knots * 1852.0 / 3600.0;
    }

    /** Furthest a matching AIS report can be from the image position, in metres. */
    public double borderMarginMeters() {
        return baseToleranceMeters + knotsToMps(maxSpeedKnots) * matchWindow.toSeconds();
    }
}
