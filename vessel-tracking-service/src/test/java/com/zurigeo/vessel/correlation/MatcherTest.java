package com.zurigeo.vessel.correlation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.zurigeo.events.AisPosition;
import com.zurigeo.events.VesselDetectionEvent;
import com.zurigeo.vessel.VesselTrackingProperties;

class MatcherTest {

    static final Instant T = Instant.parse("2026-11-20T06:12:00Z");
    private final Matcher matcher = new Matcher(VesselTrackingProperties.defaults());

    static VesselDetectionEvent detection(double lat, double lon) {
        return new VesselDetectionEvent("d", "s", T, lat, lon, 40.0, 0.9, "SAR_VESSEL", null, null, "CLIENT_SAR");
    }

    static AisPosition ais(String mmsi, Instant t, double lat, double lon, Double knots) {
        return new AisPosition(mmsi, t, lat, lon, knots, 90.0, 30, "FV " + mmsi);
    }

    @Test
    void sameTimeSamePlaceMatches() {
        assertThat(matcher.bestMatch(detection(5.0, -0.8), List.of(ais("1", T, 5.001, -0.8, 0.0)))).isPresent();
    }

    @Test
    void aMovingVesselMatchesWhereItCouldHaveGot() {
        // 8 min earlier at 12 kn it could have covered ~3 km; it is 2.5 km away.
        AisPosition earlier = ais("1", T.minusSeconds(480), 5.0, -0.8225, 12.0);
        assertThat(matcher.bestMatch(detection(5.0, -0.8), List.of(earlier))).isPresent();
        // The same distance for a vessel reporting 0 kn is not plausible.
        AisPosition stopped = ais("2", T.minusSeconds(480), 5.0, -0.8225, 0.0);
        assertThat(matcher.bestMatch(detection(5.0, -0.8), List.of(stopped))).isEmpty();
    }

    @Test
    void reportsOutsideTheTimeWindowNeverMatch() {
        assertThat(matcher.bestMatch(detection(5.0, -0.8), List.of(ais("1", T.minusSeconds(3600), 5.0, -0.8, 0.0))))
                .isEmpty();
    }

    @Test
    void theClosestPlausibleCandidateWins() {
        AisPosition near = ais("near", T, 5.0005, -0.8, 0.0);
        AisPosition far = ais("far", T, 5.003, -0.8, 0.0);
        assertThat(matcher.bestMatch(detection(5.0, -0.8), List.of(far, near))).map(AisPosition::mmsi).hasValue("near");
    }

    @Test
    void aCanoeAlongsideATrawlerDoesNotTakeTheTrawlersIdentityWhenAisGivesItsLength() {
        AisPosition trawler = new AisPosition("627000004", T, 5.0, -0.8, 0.3, null, 30, "GOLDEN NET", 52.0);
        VesselDetectionEvent canoe = new VesselDetectionEvent("c", "s", T, 5.0008, -0.8, 9.0, 0.9, "SAR_VESSEL",
                null, null, "CLIENT_SAR");
        VesselDetectionEvent hull = new VesselDetectionEvent("h", "s", T, 5.0, -0.8, 35.0, 0.9, "SAR_VESSEL",
                null, null, "CLIENT_SAR");                                // radar under-estimates: still a match
        assertThat(matcher.bestMatch(canoe, List.of(trawler))).isEmpty();
        assertThat(matcher.bestMatch(hull, List.of(trawler))).isPresent();
        // Without AIS dimensions only position and time can decide.
        assertThat(matcher.bestMatch(canoe, List.of(ais("627000004", T, 5.0, -0.8, 0.3)))).isPresent();
    }
}
