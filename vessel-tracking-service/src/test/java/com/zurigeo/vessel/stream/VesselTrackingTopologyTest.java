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
}
