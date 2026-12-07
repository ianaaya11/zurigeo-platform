package com.zurigeo.vessel.correlation;

/**
 * What we know about one radar-only track. Boxed fields so state from older releases still loads.
 *
 * @param decision UNDECIDED, ASSOCIATED (an AIS vessel's own echo: dropped) or INDEPENDENT
 */
public record RadarTrackState(String decision, Integer points, String candidateMmsi, Integer matches,
                              Long lastTargetReportMillis, Long lastSeenMillis) {

    public static final String UNDECIDED = "UNDECIDED";
    public static final String ASSOCIATED = "ASSOCIATED";
    public static final String INDEPENDENT = "INDEPENDENT";

    public RadarTrackState {
        decision = decision == null ? UNDECIDED : decision;
        points = points == null ? 0 : points;
        matches = matches == null ? 0 : matches;
    }

    public static RadarTrackState fresh() {
        return new RadarTrackState(UNDECIDED, 0, null, 0, null, null);
    }

    /** Counts one point while undecided; a match only counts toward the first AIS vessel it coincided with. */
    public RadarTrackState observe(String nearMmsi, long t) {
        String candidate = candidateMmsi == null ? nearMmsi : candidateMmsi;
        int m = matches + (nearMmsi != null && nearMmsi.equals(candidate) ? 1 : 0);
        return new RadarTrackState(decision, points + 1, candidate, m, lastTargetReportMillis, t);
    }

    public RadarTrackState decide(int decidePoints, int minMatches) {
        if (!UNDECIDED.equals(decision) || points < decidePoints) {
            return this;
        }
        return new RadarTrackState(matches >= minMatches ? ASSOCIATED : INDEPENDENT, points, candidateMmsi, matches,
                lastTargetReportMillis, lastSeenMillis);
    }

    public RadarTrackState seen(long t) {
        return new RadarTrackState(decision, points, candidateMmsi, matches, lastTargetReportMillis, t);
    }

    public RadarTrackState reported(long t) {
        return new RadarTrackState(decision, points, candidateMmsi, matches, t, lastSeenMillis);
    }
}
