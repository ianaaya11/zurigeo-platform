package com.zurigeo.vessel.correlation;

import java.time.Duration;
import java.time.Instant;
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

import com.zurigeo.events.DetectionEvent;
import com.zurigeo.events.Domains;
import com.zurigeo.events.VesselInfo;
import com.zurigeo.vessel.VesselTrackingProperties;

/**
 * Second half of encounter detection, keyed by vessel pair: strings {@link Contact}s into a meeting
 * and emits one AIS_ENCOUNTER detection once it has lasted {@code minDuration}. A gap longer than
 * {@code maxGap} ends the meeting; contacts arriving again later start a new one.
 *
 * <p>The fishing vessel, if exactly one party declares fishing, becomes the detection's primary
 * vessel (licence lookup, alert wording); the other is the partner.
 */
public class EncounterProcessor implements Processor<String, Contact, String, DetectionEvent> {

    public static final String STORE = "encounter-state";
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
        long t = c.timeMillis();
        long gap = cfg.maxGap().toMillis();
        maxSeenMillis = Math.max(maxSeenMillis, t);
        EncounterState state = states.get(pair);
        if (state == null || t > state.lastMillis() + gap) {
            state = EncounterState.start(c);            // first contact, or they met again after parting
        } else if (t < state.startMillis() - gap || state.alreadyHas(c)) {
            return;                                     // late contact of an earlier meeting, or a duplicate
        } else {
            state = state.add(c);
        }
        if (!state.emitted() && state.contacts() >= cfg.minContacts()
                && state.durationMillis() >= cfg.minDuration().toMillis()) {
            context.forward(new Record<>(pair, toDetection(c.mmsiA(), c.mmsiB(), state), record.timestamp()));
            state = state.markEmitted();
        }
        states.put(pair, state);
    }

    static DetectionEvent toDetection(String mmsiA, String mmsiB, EncounterState s) {
        boolean bIsTheFishingOne = isFishing(s.shipTypeB()) && !isFishing(s.shipTypeA());
        String primary = bIsTheFishingOne ? mmsiB : mmsiA;
        String partner = bIsTheFishingOne ? mmsiA : mmsiB;
        Integer primaryType = bIsTheFishingOne ? s.shipTypeB() : s.shipTypeA();
        Integer partnerType = bIsTheFishingOne ? s.shipTypeA() : s.shipTypeB();
        Instant start = Instant.ofEpochMilli(s.startMillis());
        Instant end = Instant.ofEpochMilli(s.lastMillis());
        LocalDate from = start.atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate to = end.atZone(ZoneOffset.UTC).toLocalDate();
        int minutes = (int) (s.durationMillis() / 60_000);
        return new DetectionEvent("ais-encounter:" + mmsiA + ":" + mmsiB + ":" + s.startMillis(), "ais",
                Domains.FISHING, end, from, to, s.centroidLat(), s.centroidLon(), 0, null, null, KIND, 0.8,
                new VesselInfo(primary, true, null, null, "AIS", primaryType, null, minutes, null, partner,
                        partnerType));
    }

    private static boolean isFishing(Integer shipType) {
        return shipType != null && shipType == VesselInfo.SHIP_TYPE_FISHING;
    }

    /** Meetings long over. Kept a day after the last contact so late contacts don't restart them. */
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
