package com.zurigeo.vessel.correlation;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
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

import com.zurigeo.events.DetectionEvent;
import com.zurigeo.events.Domains;
import com.zurigeo.events.RadarTrackPoint;
import com.zurigeo.events.VesselInfo;
import com.zurigeo.vessel.VesselTrackingProperties;

/**
 * Second half of encounter detection, keyed by vessel pair: strings {@link Contact}s into meetings
 * and emits one AIS_ENCOUNTER detection once a continuous stretch (no gap over {@code maxGap}) has
 * lasted {@code minDuration}. Contacts may arrive in any order: see {@link EncounterState}.
 *
 * <p>The primary vessel (licence lookup, alert wording) is the AIS fishing vessel if there is one,
 * else an AIS vessel; the other is the partner. A party may be a coastal radar target without AIS
 * ({@code radar:} identity): then the detection carries its track id instead of an MMSI.
 */
public class EncounterProcessor implements Processor<String, Contact, String, DetectionEvent> {

    /** Renamed from "encounter-state" when the state changed shape: a fresh store, no old JSON to read. */
    public static final String STORE = "encounter-runs";
    public static final String KIND = "AIS_ENCOUNTER";
    private static final Duration KEEP_ENDED = Duration.ofDays(1);

    private final VesselTrackingProperties.Encounter cfg;
    private ProcessorContext<String, DetectionEvent> context;
    private KeyValueStore<String, EncounterState> states;
    private long maxSeenMillis;

    public EncounterProcessor(VesselTrackingProperties props) {
        this.cfg = props.encounter();
    }

    @Override
    public void init(ProcessorContext<String, DetectionEvent> context) {
        this.context = context;
        this.states = context.getStateStore(STORE);
        context.schedule(Duration.ofMinutes(1), PunctuationType.WALL_CLOCK_TIME, now -> evictEnded());
    }

    @Override
    public void process(Record<String, Contact> record) {
        Contact c = record.value();
        String pair = record.key();
        maxSeenMillis = Math.max(maxSeenMillis, c.timeMillis());
        EncounterState state = states.get(pair);
        if (state == null) {
            state = EncounterState.empty();
        }
        if (state.knows(c)) {
            return;                                     // the same minute, seen from the other vessel's report
        }
        state = state.add(c);
        if (state.knows(c)) {                           // false only if older than a day: dropped
            Optional<EncounterState.Stretch> report = state.toReport(c.timeMillis(), cfg);
            if (report.isPresent()) {
                context.forward(new Record<>(pair, toDetection(c.mmsiA(), c.mmsiB(), state, report.get()),
                        record.timestamp()));
                state = state.withReported(report.get());
            } else {
                state = state.widenReported(c.timeMillis(), cfg.maxGap().toMillis());
            }
        }
        states.put(pair, state);
    }

    static DetectionEvent toDetection(String idA, String idB, EncounterState s, EncounterState.Stretch run) {
        // Primary: the AIS fishing vessel if there is one, else an AIS vessel, else A. The other is the partner.
        boolean bFirst = rank(idB, s.shipTypeB()) > rank(idA, s.shipTypeA());
        String primary = bFirst ? idB : idA;
        String partner = bFirst ? idA : idB;
        Integer primaryType = bFirst ? s.shipTypeB() : s.shipTypeA();
        Integer partnerType = bFirst ? s.shipTypeA() : s.shipTypeB();
        Double primaryLength = bFirst ? s.lengthB() : s.lengthA();
        Double partnerLength = bFirst ? s.lengthA() : s.lengthB();
        boolean primaryRadar = RadarTrackPoint.isRadarIdentity(primary);
        boolean partnerRadar = RadarTrackPoint.isRadarIdentity(partner);
        Instant start = Instant.ofEpochMilli(run.startMillis());
        Instant end = Instant.ofEpochMilli(run.endMillis());
        LocalDate from = start.atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate to = end.atZone(ZoneOffset.UTC).toLocalDate();
        int minutes = (int) (run.durationMillis() / 60_000);
        String source = primaryRadar || partnerRadar ? "AIS+COASTAL_RADAR" : "AIS";
        if (primaryRadar && partnerRadar) {
            source = RadarTrackProcessor.SOURCE;
        }
        return new DetectionEvent("ais-encounter:" + idA + ":" + idB + ":" + run.startMillis(), "ais",
                Domains.FISHING, end, from, to, s.centroidLat(), s.centroidLon(), 0, null, null, KIND, 0.8,
                new VesselInfo(primaryRadar ? null : primary, !primaryRadar, primaryLength, null, source, primaryType,
                        null, minutes, null, partnerRadar ? null : partner, partnerType, null,
                        primaryRadar ? RadarTrackPoint.trackOf(primary) : null,
                        partnerRadar ? RadarTrackPoint.trackOf(partner) : null, partnerLength));
    }

    private static int rank(String id, Integer shipType) {
        if (RadarTrackPoint.isRadarIdentity(id)) {
            return 0;
        }
        return isFishing(shipType) ? 2 : 1;
    }

    private static boolean isFishing(Integer shipType) {
        return shipType != null && shipType == VesselInfo.SHIP_TYPE_FISHING;
    }

    /** Pairs with no contact for a day. Keeps the store bounded to recent pairs. */
    private void evictEnded() {
        if (maxSeenMillis == 0) {
            return;
        }
        long cutoff = maxSeenMillis - KEEP_ENDED.toMillis();
        List<String> ended = new ArrayList<>();
        try (KeyValueIterator<String, EncounterState> it = states.all()) {
            while (it.hasNext()) {
                KeyValue<String, EncounterState> kv = it.next();
                if (kv.value.lastMillis() < cutoff) {
                    ended.add(kv.key);
                }
            }
        }
        ended.forEach(states::delete);
    }
}
