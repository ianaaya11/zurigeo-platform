package com.zurigeo.vessel.stream;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Properties;

import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TestOutputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.apache.kafka.streams.errors.LogAndContinueExceptionHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.zurigeo.events.AisPosition;
import com.zurigeo.events.DetectionEvent;
import com.zurigeo.events.LicensedVessel;
import com.zurigeo.events.RadarTrackPoint;
import com.zurigeo.events.Topics;
import com.zurigeo.events.VesselDetectionEvent;
import com.zurigeo.vessel.VesselTrackingProperties;

/** The full topology, in memory: repartitioning, state stores, punctuation and the GlobalKTable join. */
class VesselTrackingTopologyTest {

    static final Instant T = Instant.parse("2026-11-20T06:12:00Z");
    static final LocalDate DAY = LocalDate.of(2026, 11, 20);
    static final int CARGO = 70;

    private TopologyTestDriver driver;
    private TestInputTopic<String, VesselDetectionEvent> detections;
    private TestInputTopic<String, AisPosition> ais;
    private TestInputTopic<String, LicensedVessel> register;
    private TestInputTopic<String, RadarTrackPoint> radarTracks;
    private TestInputTopic<String, String> rawDetections;
    private TestOutputTopic<String, DetectionEvent> out;

    @BeforeEach
    void setUp() throws Exception {
        StreamsBuilder builder = new StreamsBuilder();
        VesselTrackingTopology.build(builder, VesselTrackingProperties.defaults());
        Properties p = new Properties();
        p.put(StreamsConfig.APPLICATION_ID_CONFIG, "vessel-tracking-test");
        p.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:9092");
        p.put(StreamsConfig.STATE_DIR_CONFIG, Files.createTempDirectory("kstreams").toString());
        p.put(StreamsConfig.DESERIALIZATION_EXCEPTION_HANDLER_CLASS_CONFIG, LogAndContinueExceptionHandler.class);
        driver = new TopologyTestDriver(builder.build(), p, Instant.parse("2026-11-25T00:00:00Z"));

        detections = driver.createInputTopic(Topics.VESSEL_DETECTIONS, new StringSerializer(),
                JsonSerde.of(VesselDetectionEvent.class).serializer());
        ais = driver.createInputTopic(Topics.AIS_POSITIONS, new StringSerializer(),
                JsonSerde.of(AisPosition.class).serializer());
        register = driver.createInputTopic(Topics.LICENSED_VESSELS, new StringSerializer(),
                JsonSerde.of(LicensedVessel.class).serializer());
        radarTracks = driver.createInputTopic(Topics.RADAR_TRACKS, new StringSerializer(),
                JsonSerde.of(RadarTrackPoint.class).serializer());
        rawDetections = driver.createInputTopic(Topics.VESSEL_DETECTIONS, new StringSerializer(), new StringSerializer());
        out = driver.createOutputTopic(Topics.DETECTIONS, Serdes.String().deserializer(),
                JsonSerde.of(DetectionEvent.class).deserializer());
    }

    @AfterEach
    void tearDown() {
        driver.close();
    }

    // ---- fixtures ------------------------------------------------------------------------------

    static VesselDetectionEvent radar(String id, double lat, double lon) {
        return new VesselDetectionEvent(id, "pass-1", T, lat, lon, 45.0, 0.92, "SAR_VESSEL", null, null, "CLIENT_SAR");
    }

    static AisPosition ping(String mmsi, Instant t, double lat, double lon, Integer shipType) {
        return new AisPosition(mmsi, t, lat, lon, 3.0, 120.0, shipType, "VESSEL " + mmsi);
    }

    /** Some vessel far away reporting after the match window: proves the AIS feed has caught up. */
    void aisFeedCaughtUp() {
        ais.pipeInput("999", ping("999", T.plus(Duration.ofMinutes(11)), 3.0, 1.0, CARGO));
    }

    void sweep() {
        driver.advanceWallClockTime(Duration.ofSeconds(5));
    }

    // ---- tests ---------------------------------------------------------------------------------

    @Test
    void radarDetectionMatchedToALicensedFishingVessel() {
        register.pipeInput("627000001", new LicensedVessel("627000001", "Nana Ama", "FV-2026-11", "TRAWL",
                DAY.minusYears(1), DAY.plusYears(1)));
        ais.pipeInput("627000001", ping("627000001", T.minusSeconds(60), 5.0203, -0.8101, AisPosition.SHIP_TYPE_FISHING));
        aisFeedCaughtUp();
        detections.pipeInput("d1", radar("d1", 5.02, -0.81));

        DetectionEvent e = out.readValue();
        assertThat(e.domain()).isEqualTo("FISHING");
        assertThat(e.vessel().aisMatched()).isTrue();
        assertThat(e.vessel().mmsi()).isEqualTo("627000001");
        assertThat(e.vessel().licensed()).isTrue();
        assertThat(e.imageryStart()).isEqualTo(DAY);
        assertThat(out.isEmpty()).isTrue();
    }

    @Test
    void fishingVesselNotOnTheRegisterIsUnlicensed() {
        ais.pipeInput("627000002", ping("627000002", T, 5.02, -0.81, AisPosition.SHIP_TYPE_FISHING));
        aisFeedCaughtUp();
        detections.pipeInput("d1", radar("d1", 5.02, -0.81));
        assertThat(out.readValue().vessel().licensed()).isFalse();
    }

    @Test
    void expiredRegistrationIsUnlicensed() {
        register.pipeInput("627000003", new LicensedVessel("627000003", "Old Timer", "FV-2024-02", "PURSE_SEINE",
                DAY.minusYears(3), DAY.minusYears(1)));
        ais.pipeInput("627000003", ping("627000003", T, 5.02, -0.81, AisPosition.SHIP_TYPE_FISHING));
        aisFeedCaughtUp();
        detections.pipeInput("d1", radar("d1", 5.02, -0.81));
        assertThat(out.readValue().vessel().licensed()).isFalse();
    }

    @Test
    void cargoShipsAreNeverCalledUnlicensed() {
        ais.pipeInput("636000001", ping("636000001", T, 5.02, -0.81, CARGO));
        aisFeedCaughtUp();
        detections.pipeInput("d1", radar("d1", 5.02, -0.81));
        DetectionEvent e = out.readValue();
        assertThat(e.vessel().aisMatched()).isTrue();
        assertThat(e.vessel().licensed()).isNull();
    }

    @Test
    void noAisNearbyOnceTheFeedHasCaughtUpIsDark() {
        aisFeedCaughtUp();
        detections.pipeInput("d1", radar("d1", 5.02, -0.81));
        DetectionEvent e = out.readValue();
        assertThat(e.vessel().aisMatched()).isFalse();
        assertThat(e.vessel().mmsi()).isNull();
        assertThat(e.vessel().licensed()).isNull();
    }

    @Test
    void aStalledAisFeedGivesUnknownNotDark() {
        detections.pipeInput("d1", radar("d1", 5.02, -0.81));
        sweep();
        assertThat(out.isEmpty()).as("still waiting for AIS").isTrue();

        driver.advanceWallClockTime(Duration.ofMinutes(31));
        DetectionEvent e = out.readValue();
        assertThat(e.vessel().aisMatched()).isNull();
    }

    @Test
    void lateAisReportsStillMatch() {
        detections.pipeInput("d1", radar("d1", 5.02, -0.81));            // image first
        ais.pipeInput("627000004", ping("627000004", T.plusSeconds(120), 5.0205, -0.8102,
                AisPosition.SHIP_TYPE_FISHING));                          // AIS for that moment arrives later
        aisFeedCaughtUp();
        sweep();
        assertThat(out.readValue().vessel().mmsi()).isEqualTo("627000004");
    }

    @Test
    void matchesAcrossACellBorder() {
        // Detection just south of the 5.1° line, AIS report ~60 m away just north of it.
        ais.pipeInput("627000005", ping("627000005", T, 5.1003, -0.85, AisPosition.SHIP_TYPE_FISHING));
        aisFeedCaughtUp();
        detections.pipeInput("d1", radar("d1", 5.0998, -0.85));
        assertThat(out.readValue().vessel().mmsi()).isEqualTo("627000005");
    }

    @Test
    void detectionsAlreadyMatchedBySourcePassStraightThroughWithLicenceLookup() {
        register.pipeInput("627000006", new LicensedVessel("627000006", "Asaase", "FV-2026-30", "LONGLINE",
                DAY.minusMonths(6), null));
        VesselDetectionEvent gfw = new VesselDetectionEvent("gfw-1", "gfw", T, 4.0, -1.0, 38.0, 0.95, "SAR_VESSEL",
                true, "627000006", "GFW_SAR");
        detections.pipeInput("gfw-1", gfw);                               // no waiting for AIS
        DetectionEvent e = out.readValue();
        assertThat(e.vessel().aisMatched()).isTrue();
        assertThat(e.vessel().licensed()).isTrue();
        assertThat(e.vessel().source()).isEqualTo("GFW_SAR");
    }

    // ---- loitering (AIS-only path) ----------------------------------------------------------------

    /** One AIS report every 15 minutes for {@code minutes}, at {@code knots}, drifting slightly. */
    void track(String mmsi, Integer shipType, Instant from, int minutes, double knots) {
        for (int m = 0; m <= minutes; m += 15) {
            ais.pipeInput(mmsi, new AisPosition(mmsi, from.plus(Duration.ofMinutes(m)), 5.10 + m * 0.0001, -0.70,
                    knots, 200.0, shipType, "VESSEL " + mmsi));
        }
    }

    java.util.List<DetectionEvent> loiteringOut() {
        return out.readValuesToList().stream().filter(e -> "AIS_LOITERING".equals(e.kind())).toList();
    }

    @Test
    void twoHoursAtFishingSpeedEmitsOneLoiteringDetectionWhateverTheDeclaredType() {
        track("636000777", CARGO, T, 150, 1.5);                     // declared cargo, 2.5 h at 1.5 kn
        var events = loiteringOut();
        assertThat(events).hasSize(1);                              // one per stretch, not one per report
        DetectionEvent e = events.getFirst();
        assertThat(e.detectionId()).isEqualTo("ais-loiter:636000777:" + T.toEpochMilli());
        assertThat(e.vessel().loiterMinutes()).isEqualTo(120);      // emitted as soon as the threshold is reached
        assertThat(e.vessel().shipType()).isEqualTo(CARGO);
        assertThat(e.vessel().speedKnots()).isEqualTo(1.5);
        assertThat(e.vessel().licensed()).isNull();                 // cargo: licence question doesn't apply
        assertThat(e.lat()).isBetween(5.10, 5.12);
        assertThat(e.vessel().trackPattern()).isEqualTo("STRAIGHT");     // ~1.3 km due north in 2 h
    }

    // ---- track shape ------------------------------------------------------------------------------

    /** Reports every 15 min for 2 h, positions from {@code lonAt}/{@code latAt} (minute -> degrees). */
    void shapedTrack(String mmsi, java.util.function.IntToDoubleFunction latAt,
                     java.util.function.IntToDoubleFunction lonAt) {
        for (int m = 0; m <= 120; m += 15) {
            ais.pipeInput(mmsi, new AisPosition(mmsi, T.plus(Duration.ofMinutes(m)), latAt.applyAsDouble(m),
                    lonAt.applyAsDouble(m), 3.5, null, CARGO, "VESSEL " + mmsi));
        }
    }

    @Test
    void aCargoShipZigZaggingLikeATrawlerIsManoeuvring() {
        // Back and forth across ~1.1 km legs while slowly working north: how a trawl shows on AIS.
        shapedTrack("636000101", m -> 5.10 + m * 0.00005, m -> (m / 15) % 2 == 0 ? -0.70 : -0.69);
        assertThat(loiteringOut().getFirst().vessel().trackPattern()).isEqualTo("MANOEUVRING");
    }

    @Test
    void slowStraightLineTransitIsStraight() {
        shapedTrack("636000102", m -> 5.10 + m * 0.0008, m -> -0.70);     // ~1.3 km per 15 min, due north
        assertThat(loiteringOut().getFirst().vessel().trackPattern()).isEqualTo("STRAIGHT");
    }

    @Test
    void gpsJitterOnAStationaryVesselIsNotReadAsTurns() {
        // +-50 m jitter every report: every heading flips, but no leg reaches 200 m.
        shapedTrack("636000103", m -> 5.10 + ((m / 15) % 2) * 0.0004, m -> -0.70 + ((m / 15) % 3) * 0.0003);
        assertThat(loiteringOut().getFirst().vessel().trackPattern()).isEqualTo("STATIONARY");
    }

    // ---- encounters (two vessels meeting at sea) ----------------------------------------------------

    /** Two vessels reporting every 15 min for {@code minutes}, B {@code offsetDeg} north of A. */
    void alongside(String a, Integer typeA, String b, Integer typeB, double lat, double offsetDeg, int minutes,
                   double knots) {
        for (int m = 0; m <= minutes; m += 15) {
            Instant t = T.plus(Duration.ofMinutes(m));
            ais.pipeInput(a, new AisPosition(a, t, lat, -1.50, knots, null, typeA, "VESSEL " + a));
            ais.pipeInput(b, new AisPosition(b, t, lat + offsetDeg, -1.50, knots, null, typeB, "VESSEL " + b));
        }
    }

    java.util.List<DetectionEvent> encountersOut() {
        return out.readValuesToList().stream().filter(e -> "AIS_ENCOUNTER".equals(e.kind())).toList();
    }

    @Test
    void aTrawlerAndACarrierAlongsideForTwoHoursEmitOneEncounter() {
        alongside("636000500", CARGO, "627000500", AisPosition.SHIP_TYPE_FISHING, 4.35, 0.002, 150, 0.5);
        var events = encountersOut();
        assertThat(events).hasSize(1);
        DetectionEvent e = events.getFirst();
        assertThat(e.vessel().mmsi()).isEqualTo("627000500");          // the fishing vessel is the primary
        assertThat(e.vessel().shipType()).isEqualTo(AisPosition.SHIP_TYPE_FISHING);
        assertThat(e.vessel().partnerMmsi()).isEqualTo("636000500");
        assertThat(e.vessel().partnerShipType()).isEqualTo(CARGO);
        assertThat(e.vessel().loiterMinutes()).isEqualTo(120);
        assertThat(e.vessel().licensed()).isFalse();                   // fishing, not on the register
        assertThat(e.detectionId()).isEqualTo("ais-encounter:627000500:636000500:" + T.toEpochMilli());
        assertThat(e.lat()).isBetween(4.35, 4.352);
    }

    @Test
    void vesselsTooFarApartUnderWayOrNotLongEnoughAreNoEncounter() {
        alongside("1", 30, "2", CARGO, 4.0, 0.01, 180, 0.5);             // ~1.1 km apart
        alongside("3", 30, "4", CARGO, 4.2, 0.002, 180, 6.0);            // close, but steaming in company
        alongside("5", 30, "6", CARGO, 4.4, 0.002, 90, 0.5);             // only 1.5 h
        assertThat(encountersOut()).isEmpty();
    }

    /** One vessel's whole track, then the other's: vessels are keyed differently, so feeds drift apart. */
    void oneAfterTheOther(String first, Integer firstType, double firstLat, String second, Integer secondType,
                          double secondLat) {
        for (String mmsi : java.util.List.of(first, second)) {
            for (int m = 0; m <= 150; m += 15) {
                ais.pipeInput(mmsi, new AisPosition(mmsi, T.plus(Duration.ofMinutes(m)),
                        mmsi.equals(first) ? firstLat : secondLat, -1.50, 0.5, null,
                        mmsi.equals(first) ? firstType : secondType, "x"));
            }
        }
    }

    @Test
    void aMeetingIsFoundEvenWhenOneVesselsReportsAllArriveBeforeTheOthers() {
        oneAfterTheOther("627000700", 30, 4.70, "636000700", CARGO, 4.702);
        oneAfterTheOther("636000800", CARGO, 4.80, "627000800", 30, 4.802);  // carrier first this time
        oneAfterTheOther("627000900", 30, 5.0995, "636000900", CARGO, 5.1005); // and across a cell border
        assertThat(encountersOut()).extracting(e -> e.vessel().mmsi())
                .containsExactlyInAnyOrder("627000700", "627000800", "627000900");
    }

    @Test
    void aMeetingRightOnACellLineIsFound() {
        alongside("627000003", 30, "636000444", CARGO, 4.600, 0.002, 150, 0.4);  // 4.600 / 0.1 is 45.999...
        assertThat(encountersOut()).hasSize(1);
    }

    @Test
    void aMeetingAcrossACellBorderIsReportedOnce() {
        alongside("7", 30, "8", CARGO, 5.0995, 0.001, 150, 0.5);         // 5.0995 and 5.1005: two 0.1° cells
        assertThat(encountersOut()).hasSize(1);
    }

    @Test
    void aMeetingThatBreaksOffAndResumesLaterIsASecondEncounter() {
        alongside("9", 30, "10", CARGO, 4.6, 0.002, 150, 0.5);
        for (int m = 160; m <= 400; m += 15) {                            // carrier leaves; back after 4 h
            ais.pipeInput("10", new AisPosition("10", T.plus(Duration.ofMinutes(m)), 4.9, -1.2, 9.0, null, CARGO, "x"));
        }
        Instant later = T.plus(Duration.ofHours(7));
        for (int m = 0; m <= 150; m += 15) {
            Instant t = later.plus(Duration.ofMinutes(m));
            ais.pipeInput("9", new AisPosition("9", t, 4.6, -1.50, 0.5, null, 30, "x"));
            ais.pipeInput("10", new AisPosition("10", t, 4.602, -1.50, 0.5, null, CARGO, "x"));
        }
        assertThat(encountersOut()).extracting(DetectionEvent::detectionId).doesNotHaveDuplicates().hasSize(2);
    }

    @Test
    void shortStretchesAndTransitSpeedsAreIgnored() {
        track("1", AisPosition.SHIP_TYPE_FISHING, T, 90, 2.0);      // only 1.5 h
        track("2", AisPosition.SHIP_TYPE_FISHING, T, 300, 11.0);    // steaming through
        assertThat(loiteringOut()).isEmpty();
    }

    @Test
    void aBurstOfSpeedOrAReportingGapRestartsTheStretch() {
        track("3", AisPosition.SHIP_TYPE_FISHING, T, 75, 2.0);
        ais.pipeInput("3", new AisPosition("3", T.plus(Duration.ofMinutes(80)), 5.1, -0.7, 12.0, 0.0, 30, "x"));
        track("3", AisPosition.SHIP_TYPE_FISHING, T.plus(Duration.ofMinutes(85)), 75, 2.0);
        track("4", AisPosition.SHIP_TYPE_FISHING, T, 75, 2.0);
        track("4", AisPosition.SHIP_TYPE_FISHING, T.plus(Duration.ofMinutes(130)), 75, 2.0); // 55 min silent
        assertThat(loiteringOut()).isEmpty();
    }

    @Test
    void loiteringFishingVesselsGetTheRegisterLookup() {
        register.pipeInput("627000010", new LicensedVessel("627000010", "Obaatan", "FV-2026-40", "TRAWL",
                DAY.minusYears(1), null));
        track("627000010", AisPosition.SHIP_TYPE_FISHING, T, 120, 2.5);
        track("627000011", AisPosition.SHIP_TYPE_FISHING, T, 120, 2.5);
        var byMmsi = loiteringOut().stream()
                .collect(java.util.stream.Collectors.toMap(e -> e.vessel().mmsi(), e -> e.vessel()));
        assertThat(byMmsi.get("627000010").licensed()).isTrue();
        assertThat(byMmsi.get("627000011").licensed()).isFalse();
    }

    @Test
    void malformedAndInvalidInputIsSkippedWithoutStoppingTheStream() {
        rawDetections.pipeInput("bad", "{not json");
        detections.pipeInput("bad2", radar("bad2", 95.0, -0.81));        // impossible latitude
        aisFeedCaughtUp();
        detections.pipeInput("d1", radar("d1", 5.02, -0.81));
        assertThat(out.readKeyValuesToList()).extracting(kv -> kv.key).containsExactly("d1");
    }

    // ---- small craft alongside a large vessel (saiko) -----------------------------------------------

    static VesselDetectionEvent target(String id, String pass, double lat, double lon, double lengthM) {
        return new VesselDetectionEvent(id, pass, T, lat, lon, lengthM, 0.9, "SAR_VESSEL", null, null, "CLIENT_SAR");
    }

    java.util.List<DetectionEvent> alongsideOut() {
        return out.readValuesToList().stream().filter(e -> "SMALL_CRAFT_ALONGSIDE".equals(e.kind())).toList();
    }

    void passSettles() {
        driver.advanceWallClockTime(Duration.ofSeconds(65));
    }

    @Test
    void canoesAlongsideATrawlerInOneImageProduceADerivedDetectionNamingTheTrawler() {
        ais.pipeInput("627000050", ping("627000050", T, 4.3001, -1.4001, AisPosition.SHIP_TYPE_FISHING));
        aisFeedCaughtUp();
        detections.pipeInput("big", target("big", "pass-7", 4.30, -1.40, 48));
        detections.pipeInput("c1", target("c1", "pass-7", 4.3008, -1.40, 11));      // ~90 m
        detections.pipeInput("c2", target("c2", "pass-7", 4.2995, -1.4005, 9));     // ~80 m
        detections.pipeInput("far", target("far", "pass-7", 4.31, -1.40, 10));       // ~1.1 km: not alongside
        detections.pipeInput("old", target("old", "pass-6", 4.3002, -1.40, 10));     // another pass
        assertThat(alongsideOut()).isEmpty();                                        // waits for the pass to settle

        passSettles();
        var events = alongsideOut();
        assertThat(events).hasSize(1);
        DetectionEvent e = events.getFirst();
        assertThat(e.detectionId()).isEqualTo("alongside:big");
        assertThat(e.vessel().smallCraftAlongside()).isEqualTo(2);
        assertThat(e.vessel().mmsi()).isEqualTo("627000050");                       // AIS-correlated like any detection
        assertThat(e.vessel().licensed()).isFalse();
        assertThat(e.vessel().lengthM()).isEqualTo(48.0);
    }

    @Test
    void canoesAcrossACellBorderAndOnesArrivingDuringTheWaitAreCounted() {
        aisFeedCaughtUp();
        detections.pipeInput("big", target("big", "pass-8", 5.0998, -0.60, 35));     // cell row 50
        detections.pipeInput("c1", target("c1", "pass-8", 5.1003, -0.60, 8));       // row 51, ~55 m away
        driver.advanceWallClockTime(Duration.ofSeconds(30));
        detections.pipeInput("c2", target("c2", "pass-8", 5.0996, -0.6002, 8));     // later in the burst
        passSettles();
        var e = alongsideOut().getFirst();
        assertThat(e.vessel().smallCraftAlongside()).isEqualTo(2);
        assertThat(e.vessel().aisMatched()).isFalse();                               // a dark mother vessel
    }

    @Test
    void canoesOnTheirOwnOrNextToMidSizedBoatsProduceNothingExtra() {
        aisFeedCaughtUp();
        detections.pipeInput("c1", target("c1", "pass-9", 4.50, -1.00, 9));
        detections.pipeInput("c2", target("c2", "pass-9", 4.5005, -1.00, 10));
        detections.pipeInput("mid", target("mid", "pass-9", 4.5002, -1.0002, 17));  // neither small nor large
        detections.pipeInput("big", target("big", "pass-9", 4.60, -1.00, 50));      // canoes are 11 km away
        passSettles();
        assertThat(alongsideOut()).isEmpty();
    }

    // ---- coastal radar tracks ---------------------------------------------------------------------

    void radarPoint(String station, String track, Instant t, double lat, double lon, double knots, Double lengthM,
                    String mmsi) {
        radarTracks.pipeInput(station + "/" + track,
                new RadarTrackPoint(station, track, t, lat, lon, knots, null, lengthM, mmsi));
    }

    void aisSlow(String mmsi, Integer type, Instant t, double lat, double lon) {
        ais.pipeInput(mmsi, new AisPosition(mmsi, t, lat, lon, 0.4, null, type, "VESSEL " + mmsi));
    }

    java.util.List<DetectionEvent> ofKind(java.util.List<DetectionEvent> all, String kind) {
        return all.stream().filter(e -> kind.equals(e.kind())).toList();
    }

    @Test
    void aRadarTrackSittingOnAnAisVesselFromTheStartIsItsOwnEchoAndAddsNothing() {
        for (int m = 0; m <= 150; m += 15) {
            Instant t = T.plus(Duration.ofMinutes(m));
            aisSlow("627000060", AisPosition.SHIP_TYPE_FISHING, t, 4.40, -1.60);
            radarPoint("GH-TAK", "T-1", t.plusSeconds(20), 4.4004, -1.6003, 0.4, 45.0, null);   // ~55 m off: GPS vs radar
        }
        var all = out.readValuesToList();
        assertThat(ofKind(all, "COASTAL_RADAR_TARGET")).isEmpty();
        assertThat(ofKind(all, "AIS_ENCOUNTER")).isEmpty();                    // no meeting with itself
        assertThat(ofKind(all, "RADAR_LOITERING")).isEmpty();
        assertThat(ofKind(all, "AIS_LOITERING")).extracting(e -> e.vessel().mmsi()).containsExactly("627000060");
    }

    @Test
    void anIndependentTargetWithoutAisIsReportedLiveAsADarkTargetEveryHalfHour() {
        for (int m = 0; m <= 65; m += 5) {
            radarPoint("GH-TEMA", "T-7", T.plus(Duration.ofMinutes(m)), 5.05 + m * 0.0005, -0.95, 9.0, 40.0, null);
        }
        var targets = ofKind(out.readValuesToList(), "COASTAL_RADAR_TARGET");
        assertThat(targets).hasSize(2);                                       // decided at minute 20, again at 50
        DetectionEvent e = targets.getFirst();
        assertThat(e.detectedAt()).isEqualTo(T.plus(Duration.ofMinutes(20)));
        assertThat(e.vessel().mmsi()).isNull();
        assertThat(e.vessel().aisMatched()).isFalse();
        assertThat(e.vessel().trackId()).isEqualTo("GH-TEMA/T-7");
        assertThat(e.vessel().source()).isEqualTo("COASTAL_RADAR");
        assertThat(e.vessel().lengthM()).isEqualTo(40.0);
    }

    @Test
    void aCanoeIsNotReportedOnItsOwnButItsBehaviourIsTrackedUnderItsTrackId() {
        // One point per 10 min (a real station: every few seconds): the first 5 decide the track, so 3 h in total.
        for (int m = 0; m <= 180; m += 10) {
            radarPoint("GH-TAK", "T-55", T.plus(Duration.ofMinutes(m)), 5.10, -0.80 + (m / 10 % 2) * 0.01, 2.5, 9.0,
                    null);
        }
        var all = out.readValuesToList();
        assertThat(ofKind(all, "COASTAL_RADAR_TARGET")).isEmpty();
        var loiter = ofKind(all, "RADAR_LOITERING");
        assertThat(loiter).hasSize(1);
        assertThat(loiter.getFirst().vessel().mmsi()).isNull();
        assertThat(loiter.getFirst().vessel().trackId()).isEqualTo("GH-TAK/T-55");
        assertThat(loiter.getFirst().vessel().lengthM()).isEqualTo(9.0);
        assertThat(loiter.getFirst().vessel().trackPattern()).isEqualTo("MANOEUVRING");
    }

    @Test
    void aCanoeThatComesAlongsideATrawlerMeetsItEvenThoughItEndsUpOnTheTrawlersPosition() {
        for (int m = 0; m <= 150; m++) {
            Instant t = T.plus(Duration.ofMinutes(m));
            if (m % 5 == 0) {
                aisSlow("627000070", AisPosition.SHIP_TYPE_FISHING, t, 4.50, -1.70);
            }
            if (m < 5) {                                                      // first minutes: 2 km out, heading in
                radarPoint("GH-TAK", "T-118", t, 4.518 - m * 0.002, -1.70, 6.0, 9.0, null);
            } else if (m % 5 == 0) {
                radarPoint("GH-TAK", "T-118", t, 4.5003, -1.70, 0.3, 9.0, null);  // tied up alongside (~30 m)
            }
        }
        var meetings = ofKind(out.readValuesToList(), "AIS_ENCOUNTER");
        assertThat(meetings).hasSize(1);
        var v = meetings.getFirst().vessel();
        assertThat(v.mmsi()).isEqualTo("627000070");                          // the trawler is the primary
        assertThat(v.licensed()).isFalse();
        assertThat(v.partnerMmsi()).isNull();
        assertThat(v.partnerTrackId()).isEqualTo("GH-TAK/T-118");
        assertThat(v.partnerLengthM()).isEqualTo(9.0);
        assertThat(v.source()).isEqualTo("AIS+COASTAL_RADAR");
    }

    @Test
    void aTrackTheStationAlreadyFusedWithAisCountsUnderThatMmsi() {
        for (int m = 0; m <= 150; m += 15) {
            radarPoint("GH-TEMA", "T-9", T.plus(Duration.ofMinutes(m)), 5.10 + m * 0.0001, -0.70, 1.5, 120.0, "636000900");
        }
        var all = out.readValuesToList();
        assertThat(ofKind(all, "AIS_LOITERING")).extracting(e -> e.vessel().mmsi()).containsExactly("636000900");
        assertThat(ofKind(all, "COASTAL_RADAR_TARGET")).isEmpty();
    }
}
