package com.zurigeo.vessel.correlation;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.processor.PunctuationType;
import org.apache.kafka.streams.processor.api.Processor;
import org.apache.kafka.streams.processor.api.ProcessorContext;
import org.apache.kafka.streams.processor.api.Record;
import org.apache.kafka.streams.state.KeyValueIterator;
import org.apache.kafka.streams.state.KeyValueStore;
import org.apache.kafka.streams.state.WindowStore;
import org.apache.kafka.streams.state.WindowStoreIterator;

import com.zurigeo.events.AisPosition;
import com.zurigeo.events.VesselDetectionEvent;
import com.zurigeo.vessel.VesselTrackingProperties;

/**
 * Space-time join of radar detections with AIS, per grid cell.
 *
 * <ul>
 *   <li>AIS reports are kept in a window store (by cell, by event time) for {@code aisRetention}.</li>
 *   <li>A detection is held until the AIS feed's event time (the watermark) has passed the end of its
 *       match window, so a report that arrives a little late can still match. Then it is MATCHED or
 *       DARK.</li>
 *   <li>If the AIS feed stalls for {@code maxWait}, the detection goes out with AIS status UNKNOWN.
 *       Calling it "dark" without AIS data would manufacture false leads.</li>
 * </ul>
 * All state lives in changelogged stores, so a restart resumes exactly where it left off.
 */
public class CorrelationProcessor implements Processor<String, CellInput, String, Correlated> {

    public static final String AIS_STORE = "ais-by-cell";
    public static final String PENDING_STORE = "pending-detections";
    public static final String WATERMARK_STORE = "ais-watermark";
    private static final String WATERMARK_KEY = "max";

    private final VesselTrackingProperties props;
    private final Matcher matcher;

    private ProcessorContext<String, Correlated> context;
    private WindowStore<String, AisPosition> ais;
    private KeyValueStore<String, PendingDetection> pending;
    private KeyValueStore<String, Long> watermark;

    public CorrelationProcessor(VesselTrackingProperties props) {
        this.props = props;
        this.matcher = new Matcher(props);
    }

    @Override
    public void init(ProcessorContext<String, Correlated> context) {
        this.context = context;
        this.ais = context.getStateStore(AIS_STORE);
        this.pending = context.getStateStore(PENDING_STORE);
        this.watermark = context.getStateStore(WATERMARK_STORE);
        context.schedule(props.punctuateInterval(), PunctuationType.WALL_CLOCK_TIME, this::sweep);
    }

    @Override
    public void process(Record<String, CellInput> record) {
        CellInput in = record.value();
        if (in.ais() != null) {
            long t = in.ais().timestamp().toEpochMilli();
            ais.put(record.key(), in.ais(), t);
            Long current = watermark.get(WATERMARK_KEY);
            if (current == null || t > current) {
                watermark.put(WATERMARK_KEY, t);
            }
        } else if (in.detection() != null) {
            PendingDetection p = new PendingDetection(in.detection(), record.key(), context.currentSystemTimeMs());
            if (!tryResolve(p, context.currentSystemTimeMs())) {
                pending.put(in.detection().detectionId(), p);
            }
        }
    }

    /** Re-checks every waiting detection. The pending set is small: it only holds the last few minutes. */
    void sweep(long now) {
        List<KeyValue<String, PendingDetection>> waiting = new ArrayList<>();
        try (KeyValueIterator<String, PendingDetection> it = pending.all()) {
            it.forEachRemaining(waiting::add);
        }
        for (KeyValue<String, PendingDetection> kv : waiting) {
            if (tryResolve(kv.value, now)) {
                pending.delete(kv.key);
            }
        }
    }

    private boolean tryResolve(PendingDetection p, long now) {
        VesselDetectionEvent d = p.detection();
        long windowEnd = d.detectedAt().plus(props.matchWindow()).toEpochMilli();
        Long mark = watermark.get(WATERMARK_KEY);
        if (mark != null && mark >= windowEnd) {
            emit(d, match(p));
            return true;
        }
        if (now - p.receivedAtMillis() >= props.maxWait().toMillis()) {
            emit(d, new Correlated(d, null, null, null));          // AIS coverage unavailable
            return true;
        }
        return false;
    }

    private Correlated match(PendingDetection p) {
        VesselDetectionEvent d = p.detection();
        long from = d.detectedAt().minus(props.matchWindow()).toEpochMilli();
        long to = d.detectedAt().plus(props.matchWindow()).toEpochMilli();
        List<AisPosition> candidates = new ArrayList<>();
        try (WindowStoreIterator<AisPosition> it = ais.fetch(p.cell(), from, to)) {
            it.forEachRemaining(kv -> candidates.add(kv.value));
        }
        Optional<AisPosition> best = matcher.bestMatch(d, candidates);
        return best.map(a -> new Correlated(d, true, a.mmsi(), a.shipType() == null ? null : a.isFishingVessel()))
                .orElseGet(() -> new Correlated(d, false, null, null));
    }

    private void emit(VesselDetectionEvent d, Correlated c) {
        context.forward(new Record<>(d.detectionId(), c, d.detectedAt().toEpochMilli()));
    }
}
