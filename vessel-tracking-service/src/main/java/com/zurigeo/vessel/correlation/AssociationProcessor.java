package com.zurigeo.vessel.correlation;

import java.time.Duration;
import java.time.Instant;

import org.apache.kafka.streams.processor.api.Processor;
import org.apache.kafka.streams.processor.api.ProcessorContext;
import org.apache.kafka.streams.processor.api.Record;
import org.apache.kafka.streams.state.WindowStore;
import org.apache.kafka.streams.state.WindowStoreIterator;

import com.zurigeo.events.AisPosition;
import com.zurigeo.events.RadarTrackPoint;
import com.zurigeo.vessel.VesselTrackingProperties;

/**
 * Runs on the by-cell stream next to the satellite correlation: keeps a short window of AIS per cell
 * and, for each radar-only track point (sent to its own cell), names the AIS vessel it coincides with,
 * if any. {@link RadarTrackProcessor} decides from those hints, per track.
 */
public class AssociationProcessor implements Processor<String, CellInput, String, RadarHint> {

    public static final String STORE = "association-ais";
    public static final Duration RETENTION = Duration.ofHours(1);

    private final VesselTrackingProperties props;
    private ProcessorContext<String, RadarHint> context;
    private WindowStore<String, AisPosition> ais;

    public AssociationProcessor(VesselTrackingProperties props) {
        this.props = props;
    }

    @Override
    public void init(ProcessorContext<String, RadarHint> context) {
        this.context = context;
        this.ais = context.getStateStore(STORE);
    }

    @Override
    public void process(Record<String, CellInput> record) {
        CellInput in = record.value();
        if (in.ais() != null) {
            ais.put(record.key(), in.ais(), in.ais().timestamp().toEpochMilli());
        } else if (in.radar() != null) {
            RadarTrackPoint r = in.radar();
            context.forward(new Record<>(r.identity(), new RadarHint(r, nearest(record.key(), r)), record.timestamp()));
        }
    }

    private String nearest(String cell, RadarTrackPoint r) {
        long t = r.timestamp().toEpochMilli();
        long skew = props.coastalRadar().associationSkew().toMillis();
        String best = null;
        double bestScore = 1.0;
        try (WindowStoreIterator<AisPosition> it = ais.fetch(cell, Instant.ofEpochMilli(t - skew),
                Instant.ofEpochMilli(t + skew))) {
            while (it.hasNext()) {
                AisPosition a = it.next().value;
                double dtSeconds = Math.abs(a.timestamp().toEpochMilli() - t) / 1000.0;
                double knots = a.speedKnots() != null ? a.speedKnots() : props.defaultSpeedKnots();
                double tolerance = props.coastalRadar().associationMeters()
                        + VesselTrackingProperties.knotsToMps(knots) * dtSeconds;
                double score = GeoCells.distanceMeters(r.lat(), r.lon(), a.lat(), a.lon()) / tolerance;
                if (score <= bestScore) {
                    best = a.mmsi();
                    bestScore = score;
                }
            }
        }
        return best;
    }
}
