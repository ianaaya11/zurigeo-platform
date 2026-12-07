package com.zurigeo.vessel.correlation;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.zurigeo.events.AisPosition;
import com.zurigeo.vessel.VesselTrackingProperties.Track;
import com.zurigeo.vessel.stream.JsonSerde;

class LoiterStateTest {

    /** Exactly what the previous release wrote to the loiter-state store, before track shape existed. */
    static final String BEFORE_TRACK_SHAPE = """
            {"startMillis":1796604540000,"lastMillis":1796609940000,"reports":7,"sumLat":35.721,"sumLon":-4.9,
             "sumSpeed":10.5,"shipType":70,"emitted":false}""";

    @Test
    void stateWrittenBeforeAnUpgradeStillLoadsAndStartsMeasuringShapeFromTheNextReport() {
        var serde = JsonSerde.of(LoiterState.class);
        LoiterState old = serde.deserializer().deserialize("loiter-state-changelog",
                BEFORE_TRACK_SHAPE.getBytes(StandardCharsets.UTF_8));
        assertThat(old.reports()).isEqualTo(7);
        assertThat(old.pattern(Track.defaults())).isNull();             // unknown, not "0°N 0°E"

        AisPosition next = new AisPosition("636000777", Instant.ofEpochMilli(1796610840000L), 5.107, -0.70, 1.5,
                null, 70, "OCEAN TRADER");
        LoiterState upgraded = old.add(next, Track.defaults());
        assertThat(upgraded.reports()).isEqualTo(8);
        assertThat(upgraded.lastMillis()).isEqualTo(1796610840000L);
        assertThat(upgraded.pathMeters()).isZero();                     // no phantom leg from 0°N 0°E
        assertThat(upgraded.pattern(Track.defaults())).isEqualTo("STATIONARY");
    }
}
