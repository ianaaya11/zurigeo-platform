package com.zurigeo.vessel.correlation;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import org.apache.kafka.streams.processor.api.Processor;
import org.apache.kafka.streams.processor.api.ProcessorContext;
import org.apache.kafka.streams.processor.api.Record;
import org.apache.kafka.streams.state.KeyValueStore;

import com.zurigeo.events.AisPosition;
import com.zurigeo.events.DetectionEvent;
import com.zurigeo.events.Domains;
import com.zurigeo.events.RadarTrackPoint;
import com.zurigeo.events.VesselInfo;
import com.zurigeo.vessel.VesselTrackingProperties;

/**
 * Watches each vessel's AIS track (keyed by MMSI) for a long stretch at fishing speed. Emits one
 * AIS_LOITERING detection per stretch, whatever ship type the vessel declares; enforcement decides
 * whether WHERE it happened matters (IEZ, MPA, port area), because it owns the zone boundaries.
 * The detection also carries the track's shape ({@link LoiterState#pattern}): a declared cargo ship
 * that zig-zags like a trawler is a stronger lead than one holding position.
 *
 * <p>No satellite needed, so an AIS-visible vessel can be flagged within hours, not days.
 */
public class LoiteringProcessor implements Processor<String, AisPosition, String, DetectionEvent> {

    public static final String STORE = "loiter-state";
    public static final String KIND = "AIS_LOITERING";
    /** The same behaviour, seen by coastal radar on a vessel without AIS. */
    public static final String RADAR_KIND = "RADAR_LOITERING";

    private final VesselTrackingProperties props;
    private ProcessorContext<String, DetectionEvent> context;
    private KeyValueStore<String, LoiterState> states;

    public LoiteringProcessor(VesselTrackingProperties props) {
        this.props = props;
    }

    @Override
    public void init(ProcessorContext<String, DetectionEvent> context) {
        this.context = context;
        this.states = context.getStateStore(STORE);
    }

    @Override
    public void process(Record<String, AisPosition> record) {
        AisPosition a = record.value();
        String mmsi = a.mmsi();
        LoiterState state = states.get(mmsi);
        long t = a.timestamp().toEpochMilli();
        if (state != null && t <= state.lastMillis()) {
            return;                                     // duplicate or out-of-order report
        }
        if (a.speedKnots() == null) {
            return;                                     // no speed: neither extends nor breaks the stretch
        }
        if (a.speedKnots() > props.loiterMaxSpeedKnots()) {
            states.delete(mmsi);                        // transiting: stretch over
            return;
        }
        boolean gap = state != null && t - state.lastMillis() > props.loiterMaxGap().toMillis();
        state = state == null || gap ? LoiterState.start(a) : state.add(a, props.track());
        if (!state.emitted() && state.reports() >= props.loiterMinReports()
                && state.durationMillis() >= props.loiterMinDuration().toMillis()) {
            context.forward(new Record<>(mmsi, toDetection(mmsi, state, state.pattern(props.track())), t));
            state = state.markEmitted();
        }
        states.put(mmsi, state);
    }

    static DetectionEvent toDetection(String mmsi, LoiterState s, String pattern) {
        Instant start = Instant.ofEpochMilli(s.startMillis());
        Instant end = Instant.ofEpochMilli(s.lastMillis());
        LocalDate from = start.atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate to = end.atZone(ZoneOffset.UTC).toLocalDate();
        int minutes = (int) (s.durationMillis() / 60_000);
        boolean radar = RadarTrackPoint.isRadarIdentity(mmsi);           // a coastal radar target without AIS
        return new DetectionEvent("ais-loiter:" + mmsi + ":" + s.startMillis(), "ais", Domains.FISHING, end, from, to,
                s.centroidLat(), s.centroidLon(), 0, null, null, radar ? RADAR_KIND : KIND, 0.8,
                new VesselInfo(radar ? null : mmsi, !radar, s.lengthM(), null, radar ? RadarTrackProcessor.SOURCE : "AIS",
                        s.shipType(), Math.round(s.averageSpeed() * 10) / 10.0, minutes, pattern, null, null, null,
                        radar ? RadarTrackPoint.trackOf(mmsi) : null, null, null));
    }
}
