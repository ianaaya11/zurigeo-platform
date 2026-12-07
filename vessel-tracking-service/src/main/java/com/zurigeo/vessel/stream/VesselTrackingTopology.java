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
import com.zurigeo.events.RadarTrackPoint;
import com.zurigeo.events.Topics;
import com.zurigeo.events.VesselDetectionEvent;
import com.zurigeo.events.VesselInfo;
import com.zurigeo.vessel.VesselTrackingProperties;
import com.zurigeo.vessel.correlation.AssociationProcessor;
import com.zurigeo.vessel.correlation.CellInput;
import com.zurigeo.vessel.correlation.Contact;
import com.zurigeo.vessel.correlation.Correlated;
import com.zurigeo.vessel.correlation.CorrelationProcessor;
import com.zurigeo.vessel.correlation.EncounterProcessor;
import com.zurigeo.vessel.correlation.EncounterState;
import com.zurigeo.vessel.correlation.GeoCells;
import com.zurigeo.vessel.correlation.LoiterState;
import com.zurigeo.vessel.correlation.LoiteringProcessor;
import com.zurigeo.vessel.correlation.PassClusterProcessor;
import com.zurigeo.vessel.correlation.PendingCluster;
import com.zurigeo.vessel.correlation.PendingDetection;
import com.zurigeo.vessel.correlation.ProximityProcessor;
import com.zurigeo.vessel.correlation.RadarHint;
import com.zurigeo.vessel.correlation.RadarTrackOutput;
import com.zurigeo.vessel.correlation.RadarTrackProcessor;
import com.zurigeo.vessel.correlation.RadarTrackState;

/**
 * <pre>
 * vessel-detections ─┬─ (+ SMALL_CRAFT_ALONGSIDE derived per pass, see below) ──┐
 *                    ├─ already AIS-matched by the source (GFW) ────────────────┐
 *                    └─ unmatched ─▶ key by cell ─┐                            │
 * ais-positions ─┬▶ key by cell (+ border cells) ─┴▶ repartition ┬▶ correlate ┴▶ ⋈ licensed-vessels ───────┐
 * radar-tracks ──┼▶ radar-only: own cell ────────────────────────┘└▶ associate ▶ repartition by track       │
 *                │                                                    ▶ AIS echo? drop : independent target ─┼▶ dark targets
 *                │      positions = AIS + radar fused with AIS + independent radar targets                   │
 *                └▶ positions ┬▶ key by identity ▶ repartition ▶ loitering + track shape ▶ ⋈ licensed ─────────┤
 *                             └▶ slow only, key by cell (+500 m) ▶ repartition ▶ proximity                     │
 *                                       ▶ repartition by pair ▶ encounters ▶ ⋈ licensed ──────────────────────┴▶ detections
 *
 * vessel-detections ▶ key by cell (small craft + border cells) ▶ repartition ▶ pass clustering ▶ back to the top
 * </pre>
 * An identity is an MMSI, or {@code radar:<station>/<track>} for a coastal radar target without AIS.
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
        builder.addStateStore(Stores.windowStoreBuilder(
                Stores.persistentWindowStore(ProximityProcessor.STORE, props.aisRetention(),
                        props.encounter().maxSkew().multipliedBy(2), true),
                Serdes.String(), JsonSerde.of(AisPosition.class)));
        builder.addStateStore(Stores.windowStoreBuilder(
                Stores.persistentWindowStore(PassClusterProcessor.SMALL_STORE, props.aisRetention(),
                        java.time.Duration.ofMillis(2 * 60_000), true),
                Serdes.String(), JsonSerde.of(VesselDetectionEvent.class)));
        builder.addStateStore(Stores.keyValueStoreBuilder(
                Stores.persistentKeyValueStore(PassClusterProcessor.PENDING_STORE),
                Serdes.String(), JsonSerde.of(PendingCluster.class)));
        builder.addStateStore(Stores.windowStoreBuilder(
                Stores.persistentWindowStore(AssociationProcessor.STORE, AssociationProcessor.RETENTION,
                        props.coastalRadar().associationSkew().multipliedBy(2), true),
                Serdes.String(), JsonSerde.of(AisPosition.class)));
        builder.addStateStore(Stores.keyValueStoreBuilder(
                Stores.persistentKeyValueStore(RadarTrackProcessor.STORE),
                Serdes.String(), JsonSerde.of(RadarTrackState.class)));
        builder.addStateStore(Stores.keyValueStoreBuilder(
                Stores.persistentKeyValueStore(EncounterProcessor.STORE),
                Serdes.String(), JsonSerde.of(EncounterState.class)));

        GlobalKTable<String, LicensedVessel> register = builder.globalTable(Topics.LICENSED_VESSELS,
                Consumed.with(Serdes.String(), JsonSerde.of(LicensedVessel.class)),
                Materialized.as("licensed-vessels"));

        KStream<String, VesselDetectionEvent> received = builder
                .stream(Topics.VESSEL_DETECTIONS, Consumed.with(Serdes.String(), JsonSerde.of(VesselDetectionEvent.class)))
                .filter((k, d) -> valid(d), Named.as("valid-detections"));

        // Saiko: small craft alongside a large vessel in the same image. Derived detections rejoin the
        // stream, so they get the same AIS correlation and licence lookup as the vessel itself.
        VesselTrackingProperties.SmallCraft smallCraft = props.smallCraft();
        KStream<String, VesselDetectionEvent> alongside = received
                .filter((k, d) -> d.smallCraftAlongside() == null, Named.as("not-yet-clustered"))
                .flatMap((k, d) -> {
                    if (smallCraft.isSmall(d.lengthM())) {
                        return cells.cellsWithin(d.lat(), d.lon(), smallCraft.alongsideMeters()).stream()
                                .map(cell -> org.apache.kafka.streams.KeyValue.pair(cell, d)).toList();
                    }
                    return smallCraft.isLarge(d.lengthM())
                            ? java.util.List.of(org.apache.kafka.streams.KeyValue.pair(cells.cellOf(d.lat(), d.lon()), d))
                            : java.util.List.of();
                }, Named.as("by-pass-cell"))
                .repartition(Repartitioned.<String, VesselDetectionEvent>as("by-cell-pass")
                        .withKeySerde(Serdes.String()).withValueSerde(JsonSerde.of(VesselDetectionEvent.class))
                        .withNumberOfPartitions(props.partitions()))
                .process(() -> new PassClusterProcessor(props), Named.as("pass-cluster"),
                        PassClusterProcessor.SMALL_STORE, PassClusterProcessor.PENDING_STORE);
        KStream<String, VesselDetectionEvent> detections = received.merge(alongside);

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

        KStream<String, RadarTrackPoint> radarPoints = builder
                .stream(Topics.RADAR_TRACKS, Consumed.with(Serdes.String(), JsonSerde.of(RadarTrackPoint.class)))
                .filter((k, r) -> validRadar(r), Named.as("valid-radar"));
        // A station that already fused the track with AIS tells us who it is: just another position report.
        KStream<String, AisPosition> radarFused = radarPoints
                .filter((k, r) -> r.mmsi() != null, Named.as("radar-fused"))
                .mapValues(r -> new AisPosition(r.mmsi(), r.timestamp(), r.lat(), r.lon(), r.speedKnots(), r.courseDeg(),
                        null, null, r.lengthM()));
        KStream<String, CellInput> radarByCell = radarPoints
                .filter((k, r) -> r.mmsi() == null, Named.as("radar-only"))
                .map((k, r) -> org.apache.kafka.streams.KeyValue.pair(cells.cellOf(r.lat(), r.lon()), CellInput.of(r)));

        KStream<String, CellInput> byCell = detectionsByCell.merge(aisByCell).merge(radarByCell)
                .repartition(Repartitioned.<String, CellInput>as("by-cell")
                        .withKeySerde(Serdes.String()).withValueSerde(cellInputSerde)
                        .withNumberOfPartitions(props.partitions()));
        KStream<String, Correlated> correlated = byCell
                .process(() -> new CorrelationProcessor(props), Named.as("correlate"),
                        CorrelationProcessor.AIS_STORE, CorrelationProcessor.PENDING_STORE,
                        CorrelationProcessor.WATERMARK_STORE);

        KeyValueMapper<String, Correlated, String> byMmsi = (k, c) -> c.mmsi() == null ? NO_MMSI : c.mmsi();
        KStream<String, DetectionEvent> imaged = correlated.merge(preMatched)
                .leftJoin(register, byMmsi, VesselTrackingTopology::toDetection);

        // Radar-only tracks: an AIS vessel's own echo, or an independent target (its own identity).
        KStream<String, RadarTrackOutput> radarTracks = byCell
                .process(() -> new AssociationProcessor(props), Named.as("associate"), AssociationProcessor.STORE)
                .repartition(Repartitioned.<String, RadarHint>as("by-radar-track")
                        .withKeySerde(Serdes.String()).withValueSerde(JsonSerde.of(RadarHint.class))
                        .withNumberOfPartitions(props.partitions()))
                .process(() -> new RadarTrackProcessor(props), Named.as("radar-tracks"), RadarTrackProcessor.STORE);
        KStream<String, DetectionEvent> radarTargets = radarTracks
                .filter((k, o) -> o.target() != null, Named.as("radar-targets"))
                .mapValues(RadarTrackOutput::target);
        KStream<String, AisPosition> radarIndependent = radarTracks
                .filter((k, o) -> o.position() != null, Named.as("radar-positions"))
                .mapValues(RadarTrackOutput::position);

        // Behaviour rules run on every identified position: AIS, fused radar, independent radar targets.
        KStream<String, AisPosition> positions = aisPositions.merge(radarFused).merge(radarIndependent);
        KeyValueMapper<String, DetectionEvent, String> registerKey =
                (k, e) -> e.vessel().mmsi() == null ? NO_MMSI : e.vessel().mmsi();

        // No satellite pass needed. Keyed by identity so one task sees a vessel's whole track.
        KStream<String, DetectionEvent> loitering = positions
                .selectKey((k, a) -> a.mmsi())
                .repartition(Repartitioned.<String, AisPosition>as("by-mmsi")
                        .withKeySerde(Serdes.String()).withValueSerde(JsonSerde.of(AisPosition.class))
                        .withNumberOfPartitions(props.partitions()))
                .process(() -> new LoiteringProcessor(props), Named.as("loitering"), LoiteringProcessor.STORE)
                .leftJoin(register, registerKey, VesselTrackingTopology::withLicence);

        // Encounters: slow positions to their cell (+ neighbours within reach), then one task per vessel pair.
        VesselTrackingProperties.Encounter enc = props.encounter();
        KStream<String, DetectionEvent> encounters = positions
                .filter((k, a) -> a.speedKnots() != null && a.speedKnots() <= enc.maxSpeedKnots(), Named.as("slow"))
                .flatMap((k, a) -> cells.cellsWithin(a.lat(), a.lon(), enc.maxDistanceMeters()).stream()
                        .map(cell -> org.apache.kafka.streams.KeyValue.pair(cell, a)).toList(), Named.as("slow-by-cell"))
                .repartition(Repartitioned.<String, AisPosition>as("by-cell-proximity")
                        .withKeySerde(Serdes.String()).withValueSerde(JsonSerde.of(AisPosition.class))
                        .withNumberOfPartitions(props.partitions()))
                .process(() -> new ProximityProcessor(props), Named.as("proximity"), ProximityProcessor.STORE)
                .repartition(Repartitioned.<String, Contact>as("by-pair")
                        .withKeySerde(Serdes.String()).withValueSerde(JsonSerde.of(Contact.class))
                        .withNumberOfPartitions(props.partitions()))
                .process(() -> new EncounterProcessor(props), Named.as("encounters"), EncounterProcessor.STORE)
                .leftJoin(register, registerKey, VesselTrackingTopology::withLicence);

        KStream<String, DetectionEvent> out = imaged.merge(loitering).merge(encounters).merge(radarTargets)
                .selectKey((k, e) -> e.detectionId());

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

    /** Same rule for an AIS-only detection (loitering, encounter), using the ship type the primary vessel declares. */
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
                v.withLicensed(licensed));
    }

    static DetectionEvent toDetection(Correlated c, LicensedVessel reg) {
        VesselDetectionEvent d = c.detection();
        var day = d.detectedAt().atZone(ZoneOffset.UTC).toLocalDate();
        return new DetectionEvent(d.detectionId(), d.sweepId(), Domains.FISHING, d.detectedAt(), day, day,
                d.lat(), d.lon(), 0, null, null, d.kind() == null ? "SAR_VESSEL" : d.kind(), d.confidence(),
                new VesselInfo(c.mmsi(), c.aisMatched(), d.lengthM(), licensed(c, reg), d.source(), null, null, null,
                        null, null, null, d.smallCraftAlongside(), null, null, null));
    }

    private static boolean validRadar(RadarTrackPoint r) {
        boolean ok = r != null && r.stationId() != null && r.trackId() != null && r.timestamp() != null
                && r.lat() >= -90 && r.lat() <= 90 && r.lon() >= -180 && r.lon() <= 180;
        if (!ok) {
            log.warn("Dropping invalid radar track point: {}", r);
        }
        return ok;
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
