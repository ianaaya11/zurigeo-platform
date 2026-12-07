package com.zurigeo.vessel.correlation;

import java.time.Duration;
import java.util.Optional;

import com.zurigeo.events.AisPosition;
import com.zurigeo.events.VesselDetectionEvent;
import com.zurigeo.vessel.VesselTrackingProperties;

/**
 * Decides whether an AIS report plausibly belongs to a radar detection: close enough in time, and
 * close enough in space given how far the vessel could have moved in between. Pure function.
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
        if (dt.compareTo(props.matchWindow()) > 0) {
            return Double.POSITIVE_INFINITY;
        }
        double speed = p.speedKnots() != null ? p.speedKnots() : props.defaultSpeedKnots();
        double tolerance = props.baseToleranceMeters()
                + VesselTrackingProperties.knotsToMps(speed) * dt.toMillis() / 1000.0;
        return GeoCells.distanceMeters(d.lat(), d.lon(), p.lat(), p.lon()) / tolerance;
    }
}
