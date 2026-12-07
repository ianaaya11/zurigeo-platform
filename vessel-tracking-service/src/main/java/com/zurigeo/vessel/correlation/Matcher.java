package com.zurigeo.vessel.correlation;

import java.time.Duration;
import java.util.Optional;

import com.zurigeo.events.AisPosition;
import com.zurigeo.events.VesselDetectionEvent;
import com.zurigeo.vessel.VesselTrackingProperties;

/**
 * Decides whether an AIS report plausibly belongs to a radar detection: close enough in time, close
 * enough in space given how far the vessel could have moved in between, and (when both are known) of
 * a similar size. Pure function.
 */
public final class Matcher {

    private final VesselTrackingProperties props;

    public Matcher(VesselTrackingProperties props) {
        this.props = props;
    }

    /** The best candidate (smallest distance relative to its allowed tolerance), if any qualifies. */
    public Optional<AisPosition> bestMatch(VesselDetectionEvent d, Iterable<AisPosition> candidates) {
        AisPosition best = null;
        double bestScore = Double.MAX_VALUE;
        for (AisPosition p : candidates) {
            double score = score(d, p);
            if (score <= 1.0 && score < bestScore) {
                best = p;
                bestScore = score;
            }
        }
        return Optional.ofNullable(best);
    }

    /** distance / tolerance: at most 1 means a plausible match. Infinity when outside the time window. */
    double score(VesselDetectionEvent d, AisPosition p) {
        Duration dt = Duration.between(p.timestamp(), d.detectedAt()).abs();
        if (dt.compareTo(props.matchWindow()) > 0 || !similarSize(d.lengthM(), p.lengthM())) {
            return Double.POSITIVE_INFINITY;
        }
        double speed = p.speedKnots() != null ? p.speedKnots() : props.defaultSpeedKnots();
        double tolerance = props.baseToleranceMeters()
                + VesselTrackingProperties.knotsToMps(speed) * dt.toMillis() / 1000.0;
        return GeoCells.distanceMeters(d.lat(), d.lon(), p.lat(), p.lon()) / tolerance;
    }

    private boolean similarSize(Double imageLength, Double aisLength) {
        if (imageLength == null || aisLength == null || imageLength <= 0 || aisLength <= 0) {
            return true;                                            // unknown: position and time decide
        }
        double ratio = Math.max(imageLength, aisLength) / Math.min(imageLength, aisLength);
        return ratio <= props.maxLengthRatio();
    }
}
