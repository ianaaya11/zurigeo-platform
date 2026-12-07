package com.zurigeo.vessel.correlation;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Properties;
import java.util.stream.IntStream;

import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.common.serialization.StringSerializer;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.TestInputTopic;
import org.apache.kafka.streams.TestOutputTopic;
import org.apache.kafka.streams.TopologyTestDriver;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.Produced;
import org.apache.kafka.streams.state.Stores;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.zurigeo.events.DetectionEvent;
import com.zurigeo.vessel.VesselTrackingProperties;
import com.zurigeo.vessel.stream.JsonSerde;

/**
 * The pair step on its own, fed contacts in the orders a real cluster produces: a pair straddling a
 * cell border gets its contacts from two cells, possibly hours apart in processing.
 */
class EncounterProcessorTest {

    static final Instant T = Instant.parse("2026-11-20T06:00:00Z");

    private TopologyTestDriver driver;
    private TestInputTopic<String, Contact> contacts;
    private TestOutputTopic<String, DetectionEvent> out;

    @BeforeEach
    void setUp() throws Exception {
        VesselTrackingProperties props = VesselTrackingProperties.defaults();
        StreamsBuilder b = new StreamsBuilder();
        b.addStateStore(Stores.keyValueStoreBuilder(Stores.persistentKeyValueStore(EncounterProcessor.STORE),
                Serdes.String(), JsonSerde.of(EncounterState.class)));
        b.stream("contacts", Consumed.with(Serdes.String(), JsonSerde.of(Contact.class)))
                .process(() -> new EncounterProcessor(props), EncounterProcessor.STORE)
                .to("out", Produced.with(Serdes.String(), JsonSerde.of(DetectionEvent.class)));
        Properties p = new Properties();
        p.put(StreamsConfig.APPLICATION_ID_CONFIG, "encounter-test");
        p.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, "dummy:9092");
        p.put(StreamsConfig.STATE_DIR_CONFIG, Files.createTempDirectory("kstreams").toString());
        driver = new TopologyTestDriver(b.build(), p);
        contacts = driver.createInputTopic("contacts", new StringSerializer(), JsonSerde.of(Contact.class).serializer());
        out = driver.createOutputTopic("out", Serdes.String().deserializer(),
                JsonSerde.of(DetectionEvent.class).deserializer());
    }

    @AfterEach
    void tearDown() {
        driver.close();
    }

    void contactAt(int minute) {
        Contact c = new Contact("627000003", "636000444", T.plus(Duration.ofMinutes(minute)).toEpochMilli(),
                4.601, -2.0, 220, 30, 70, null, null);
        contacts.pipeInput(c.pairKey(), c);
    }

    @Test
    void theLaterHalfArrivingFirstStillMakesOneMeetingFromTheTrueStart() {
        IntStream.of(105, 120, 135, 150).forEach(this::contactAt);         // one cell's contacts, processed early
        assertThat(out.isEmpty()).isTrue();                                 // 45 min: not yet a meeting
        IntStream.of(0, 15, 30, 45, 60, 75, 90).forEach(this::contactAt);  // the other cell catches up
        List<DetectionEvent> events = out.readValuesToList();
        assertThat(events).hasSize(1);
        assertThat(events.getFirst().detectionId()).endsWith(":" + T.toEpochMilli());
        assertThat(events.getFirst().vessel().loiterMinutes()).isEqualTo(150);
    }

    @Test
    void contactsFillingInAnAlreadyReportedMeetingDoNotReportItAgain() {
        IntStream.rangeClosed(0, 8).map(i -> i * 15).forEach(this::contactAt);
        assertThat(out.readValuesToList()).hasSize(1);
        IntStream.of(7, 22, 37, 165, 180).forEach(this::contactAt);          // duplicates from the other side, and later
        IntStream.of(150, 135).forEach(this::contactAt);
        assertThat(out.isEmpty()).isTrue();
    }

    @Test
    void twoMeetingsSeparatedByMoreThanTheGapAreReportedSeparatelyInAnyOrder() {
        IntStream.rangeClosed(0, 10).map(i -> 600 + i * 15).forEach(this::contactAt);   // the later meeting first
        IntStream.rangeClosed(0, 10).map(i -> i * 15).forEach(this::contactAt);
        assertThat(out.readValuesToList()).extracting(DetectionEvent::detectionId).hasSize(2).doesNotHaveDuplicates();
    }
}
