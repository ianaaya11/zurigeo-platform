package com.zurigeo.vessel.stream;

import java.time.ZoneOffset;

import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.GlobalKTable;
import org.apache.kafka.streams.kstream.KStream;
import org.apache.kafka.streams.kstream.KeyValueMapper;
import org.apache.kafka.streams.kstream.Materialized;
import org.apache.kafka.streams.kstream.Named;
import org.apache.kafka.streams.kstream.Produced;
import org.apache.kafka.streams.kstream.Repartitioned;
import org.apache.kafka.streams.state.Stores;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.zurigeo.events.AisPosition;
import com.zurigeo.events.DetectionEvent;
import com.zurigeo.events.Domains;
import com.zurigeo.events.LicensedVessel;
import com.zurigeo.events.Topics;
import com.zurigeo.events.VesselDetectionEvent;
import com.zurigeo.events.VesselInfo;
import com.zurigeo.vessel.VesselTrackingProperties;
import com.zurigeo.vessel.correlation.CellInput;
import com.zurigeo.vessel.correlation.Correlated;
import com.zurigeo.vessel.correlation.CorrelationProcessor;
import com.zurigeo.vessel.correlation.GeoCells;
import com.zurigeo.vessel.correlation.LoiterState;
import com.zurigeo.vessel.correlation.LoiteringProcessor;
import com.zurigeo.vessel.correlation.PendingDetection;

/**
 * <pre>
 * vessel-detections ─┬─ already AIS-matched by the source (GFW) ────────────────┐
 *                    └─ unmatched ─▶ key by cell ─┐                            │
 * ais-positions ─┬▶ key by cell (+ border cells) ─┴▶ repartition ▶ correlate ──┴▶ ⋈ licensed-vessels ─┐
 *                └▶ key by MMSI ▶ repartition ▶ loitering ▶ ⋈ licensed-vessels ───────────────────────────┴▶ detections
 * </pre>
 * Built as a plain function of a StreamsBuilder so tests run it in TopologyTestDriver, no broker.
 */
public final class VesselTrackingTopology {

    private static final Logger log = LoggerFactory.getLogger(VesselTrackingTopology.class);
    private static final String NO_MMSI = "-";

    private VesselTrackingTopology() {}

    public static KStream<String, DetectionEvent> build(StreamsBuilder builder, VesselTrackingProperties props) {
        GeoCells cells = new GeoCells(props.cellDegrees());
        JsonSerde<CellInput> cellInputSerde = JsonSerde.of(CellInput.class);

        builder.addStateStore(Stores.windowStoreBuilder(
                Stores.persistentWindowStore(CorrelationProcessor.AIS_STORE, props.aisRetention(),
                        props.matchWindow().multipliedBy(2), true),
                Serdes.String(), JsonSerde.of(AisPosition.class)));
        builder.addStateStore(Stores.keyValueStoreBuilder(
                Stores.persistentKeyValueStore(CorrelationProcessor.PENDING_STORE),
                Serdes.String(), JsonSerde.of(PendingDetection.class)));
        builder.addStateStore(Stores.keyValueStoreBuilder(
                Stores.persistentKeyValueStore(CorrelationProcessor.WATERMARK_STORE),
                Serdes.String(), Serdes.Long()));
        builder.addStateStore(Stores.keyValueStoreBuilder(
                Stores.persistentKeyValueStore(LoiteringProcessor.STORE),
                Serdes.String(), JsonSerde.of(LoiterState.class)));

        GlobalKTable<String, LicensedVessel> register = builder.globalTable(Topics.LICENSED_VESSELS,
                Consumed.with(Serdes.String(), JsonSerde.of(LicensedVessel.class)),
                Materialized.as("licensed-vessels"));

        KStream<String, VesselDetectionEvent> detections = builder
                .stream(Topics.VESSEL_DETECTIONS, Consumed.with(Serdes.String(), JsonSerde.of(VesselDetectionEvent.class)))
                .filter((k, d) -> valid(d), Named.as("valid-detections"));

        // Sources like GFW already matched against AIS: no need to correlate again.
        KStream<String, Correlated> preMatched = detections
                .filter((k, d) -> d.aisMatched() != null, Named.as("pre-matched"))
                .mapValues(d -> new Correlated(d, d.aisMatched(), d.mmsi(), null));

        KStream<String, CellInput> detectionsByCell = detections
                .filter((k, d) -> d.aisMatched() == null, Named.as("needs-matching"))
                .map((k, d) -> org.apache.kafka.streams.KeyValue.pair(cells.cellOf(d.lat(), d.lon()), CellInput.of(d)));

        KStream<String, AisPosition> aisPositions = builder
                .stream(Topics.AIS_POSITIONS, Consumed.with(Serdes.String(), JsonSerde.of(AisPosition.class)))
                .filter((k, a) -> a != null && a.mmsi() != null && a.timestamp() != null, Named.as("valid-ais"));

        KStream<String, CellInput> aisByCell = aisPositions
                .flatMap((k, a) -> cells.cellsWithin(a.lat(), a.lon(), props.borderMarginMeters()).stream()
                        .map(cell -> org.apache.kafka.streams.KeyValue.pair(cell, CellInput.of(a))).toList());

        KStream<String, Correlated> correlated = detectionsByCell.merge(aisByCell)
                .repartition(Repartitioned.<String, CellInput>as("by-cell")
                        .withKeySerde(Serdes.String()).withValueSerde(cellInputSerde)
                        .withNumberOfPartitions(props.partitions()))
                .process(() -> new CorrelationProcessor(props), Named.as("correlate"),
                        CorrelationProcessor.AIS_STORE, CorrelationProcessor.PENDING_STORE,
                        CorrelationProcessor.WATERMARK_STORE);

        KeyValueMapper<String, Correlated, String> byMmsi = (k, c) -> c.mmsi() == null ? NO_MMSI : c.mmsi();
        KStream<String, DetectionEvent> imaged = correlated.merge(preMatched)
                .leftJoin(register, byMmsi, VesselTrackingTopology::toDetection);

        // AIS-only path: no satellite pass needed. Keyed by MMSI so one task sees a vessel's whole track.
        KStream<String, DetectionEvent> loitering = aisPositions
                .selectKey((k, a) -> a.mmsi())
                .repartition(Repartitioned.<String, AisPosition>as("by-mmsi")
                        .withKeySerde(Serdes.String()).withValueSerde(JsonSerde.of(AisPosition.class))
                        .withNumberOfPartitions(props.partitions()))
                .process(() -> new LoiteringProcessor(props), Named.as("loitering"), LoiteringProcessor.STORE)
                .leftJoin(register, (k, e) -> e.vessel().mmsi(), VesselTrackingTopology::withLicence);

        KStream<String, DetectionEvent> out = imaged.merge(loitering).selectKey((k, e) -> e.detectionId());

        out.to(Topics.DETECTIONS, Produced.with(Serdes.String(), JsonSerde.of(DetectionEvent.class)));
        return out;
    }

    /**
     * Licence status is only claimed when known: on the register → valid on the day or not; matched
     * to a FISHING vessel that is not on the register → false; anything else (cargo ships, unknown
     * ship type, dark vessels) → null. Otherwise every passing tanker would be "unlicensed".
     */
    static Boolean licensed(Correlated c, LicensedVessel reg) {
        if (c.mmsi() == null) {
            return null;
        }
        if (reg != null) {
            return reg.validOn(c.detection().detectedAt().atZone(ZoneOffset.UTC).toLocalDate());
        }
        return Boolean.TRUE.equals(c.fishingVessel()) ? Boolean.FALSE : null;
    }

    /** Same rule for a loitering track, using the ship type the vessel declares. */
    static DetectionEvent withLicence(DetectionEvent e, LicensedVessel reg) {
        VesselInfo v = e.vessel();
        // Plain ifs on purpose: a ternary mixing validOn()'s primitive boolean with null unboxes to an NPE.
        Boolean licensed = null;
        if (reg != null) {
            licensed = reg.validOn(e.imageryEnd());
        } else if (v.declaresFishing()) {
            licensed = Boolean.FALSE;
        }
        return new DetectionEvent(e.detectionId(), e.sweepId(), e.domain(), e.detectedAt(), e.imageryStart(),
                e.imageryEnd(), e.lat(), e.lon(), e.areaKm2(), e.region(), e.district(), e.kind(), e.confidence(),
                new VesselInfo(v.mmsi(), v.aisMatched(), v.lengthM(), licensed, v.source(), v.shipType(),
                        v.speedKnots(), v.loiterMinutes()));
    }

    static DetectionEvent toDetection(Correlated c, LicensedVessel reg) {
        VesselDetectionEvent d = c.detection();
        var day = d.detectedAt().atZone(ZoneOffset.UTC).toLocalDate();
        return new DetectionEvent(d.detectionId(), d.sweepId(), Domains.FISHING, d.detectedAt(), day, day,
                d.lat(), d.lon(), 0, null, null, d.kind() == null ? "SAR_VESSEL" : d.kind(), d.confidence(),
                new VesselInfo(c.mmsi(), c.aisMatched(), d.lengthM(), licensed(c, reg), d.source()));
    }

    private static boolean valid(VesselDetectionEvent d) {
        boolean ok = d != null && d.detectionId() != null && !d.detectionId().isBlank() && d.detectedAt() != null
                && d.lat() >= -90 && d.lat() <= 90 && d.lon() >= -180 && d.lon() <= 180
                && d.confidence() >= 0 && d.confidence() <= 1;
        if (!ok) {
            log.warn("Dropping invalid vessel detection: {}", d);
        }
        return ok;
    }
}
