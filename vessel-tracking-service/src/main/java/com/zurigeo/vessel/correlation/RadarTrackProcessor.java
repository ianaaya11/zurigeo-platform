package com.zurigeo.vessel.correlation;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.processor.PunctuationType;
import org.apache.kafka.streams.processor.api.Processor;
import org.apache.kafka.streams.processor.api.ProcessorContext;
import org.apache.kafka.streams.processor.api.Record;
import org.apache.kafka.streams.state.KeyValueIterator;
import org.apache.kafka.streams.state.KeyValueStore;

import com.zurigeo.events.AisPosition;
import com.zurigeo.events.DetectionEvent;
import com.zurigeo.events.Domains;
import com.zurigeo.events.RadarTrackPoint;
import com.zurigeo.events.VesselInfo;
import com.zurigeo.vessel.VesselTrackingProperties;

/**
 * Per radar-only track (keyed by station/track): decides from the start of the track whether it is an
 * AIS vessel's own echo (dropped) or an independent target. An independent target's points go on, under
 * its radar identity, to the loitering and encounter rules, and a target that isn't canoe-sized is
 * reported as a COASTAL_RADAR_TARGET every {@code targetReportInterval}: a vessel with no AIS, seen
 * live, which screening treats like any other dark vessel.
 */
public class RadarTrackProcessor implements Processor<String, RadarHint, String, RadarTrackOutput> {

    public static final String STORE = "radar-track-state";
    public static final String KIND = "COASTAL_RADAR_TARGET";
    public static final String SOURCE = "COASTAL_RADAR";
    private static final Duration FORGET_AFTER = Duration.ofDays(1);

    private final VesselTrackingProperties.CoastalRadar cfg;
    private final VesselTrackingProperties.SmallCraft smallCraft;
    private ProcessorContext<String, RadarTrackOutput> context;
    private KeyValueStore<String, RadarTrackState> states;
    private long maxSeenMillis;

    public RadarTrackProcessor(VesselTrackingProperties props) {
        this.cfg = props.coastalRadar();
        this.smallCraft = props.smallCraft();
    }

    @Override
    public void init(ProcessorContext<String, RadarTrackOutput> context) {
        this.context = context;
        this.states = context.getStateStore(STORE);
        context.schedule(Duration.ofMinutes(1), PunctuationType.WALL_CLOCK_TIME, now -> forgetLostTracks());
    }

    @Override
    public void process(Record<String, RadarHint> record) {
        RadarTrackPoint p = record.value().point();
        String id = record.key();
        long t = p.timestamp().toEpochMilli();
        maxSeenMillis = Math.max(maxSeenMillis, t);
        RadarTrackState s = states.get(id);
        if (s == null) {
            s = RadarTrackState.fresh();
        }
        if (RadarTrackState.UNDECIDED.equals(s.decision())) {
            s = s.observe(record.value().nearMmsi(), t).decide(cfg.decidePoints(), cfg.associateMinMatches());
        } else {
            s = s.seen(t);
        }
        if (RadarTrackState.INDEPENDENT.equals(s.decision())) {
            AisPosition position = new AisPosition(id, p.timestamp(), p.lat(), p.lon(), p.speedKnots(), p.courseDeg(),
                    null, null, p.lengthM());
            context.forward(new Record<>(id, new RadarTrackOutput(position, null), record.timestamp()));
            boolean due = s.lastTargetReportMillis() == null
                    || t - s.lastTargetReportMillis() >= cfg.targetReportInterval().toMillis();
            if (due && !smallCraft.isSmall(p.lengthM())) {
                context.forward(new Record<>(id, new RadarTrackOutput(null, toTarget(p)), record.timestamp()));
                s = s.reported(t);
            }
        }
        states.put(id, s);
    }

    static DetectionEvent toTarget(RadarTrackPoint p) {
        LocalDate day = p.timestamp().atZone(ZoneOffset.UTC).toLocalDate();
        String track = RadarTrackPoint.trackOf(p.identity());
        return new DetectionEvent(p.identity() + ":" + p.timestamp().toEpochMilli(), p.stationId(), Domains.FISHING,
                p.timestamp(), day, day, p.lat(), p.lon(), 0, null, null, KIND, 0.8,
                new VesselInfo(null, false, p.lengthM(), null, SOURCE, null, p.speedKnots(), null, null, null, null,
                        null, track, null, null));
    }

    /** Stations drop and renumber tracks; a track not seen for a day is gone. */
    private void forgetLostTracks() {
        if (maxSeenMillis == 0) {
            return;
        }
        long cutoff = maxSeenMillis - FORGET_AFTER.toMillis();
        List<String> lost = new ArrayList<>();
        try (KeyValueIterator<String, RadarTrackState> it = states.all()) {
            while (it.hasNext()) {
                KeyValue<String, RadarTrackState> kv = it.next();
                if (kv.value.lastSeenMillis() != null && kv.value.lastSeenMillis() < cutoff) {
                    lost.add(kv.key);
                }
            }
        }
        lost.forEach(states::delete);
    }
}
