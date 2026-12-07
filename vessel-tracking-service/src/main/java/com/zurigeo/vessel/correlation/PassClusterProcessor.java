package com.zurigeo.vessel.correlation;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.apache.kafka.streams.KeyValue;
import org.apache.kafka.streams.processor.PunctuationType;
import org.apache.kafka.streams.processor.api.Processor;
import org.apache.kafka.streams.processor.api.ProcessorContext;
import org.apache.kafka.streams.processor.api.Record;
import org.apache.kafka.streams.state.KeyValueIterator;
import org.apache.kafka.streams.state.KeyValueStore;
import org.apache.kafka.streams.state.WindowStore;
import org.apache.kafka.streams.state.WindowStoreIterator;

import com.zurigeo.events.VesselDetectionEvent;
import com.zurigeo.vessel.VesselTrackingProperties;

/**
 * Small craft alongside a large vessel in the SAME image: the satellite view of saiko (catch passed
 * from trawlers to canoes at sea). Input is keyed by grid cell: large targets go to their own cell,
 * small ones also to each neighbour cell within {@code alongsideMeters}, so every small target near a
 * large one is in the large one's cell.
 *
 * <p>A pass is published as a burst, so a large target waits {@code settle} (wall clock) for the rest
 * of it, then its small craft are counted. If there are any, a derived SMALL_CRAFT_ALONGSIDE detection
 * goes out at the large target's position; it is AIS-correlated and licence-checked like any other, so
 * the alert can name the trawler. The large target's own detection is not held back.
 */
public class PassClusterProcessor implements Processor<String, VesselDetectionEvent, String, VesselDetectionEvent> {

    public static final String SMALL_STORE = "pass-small-craft";
    public static final String PENDING_STORE = "pass-pending-large";
    /** Detections of one image share a timestamp; this tolerance covers sources that stamp per tile. */
    static final long SAME_IMAGE_MILLIS = 60_000;

    private final VesselTrackingProperties.SmallCraft cfg;
    private final VesselTrackingProperties props;
    private ProcessorContext<String, VesselDetectionEvent> context;
    private WindowStore<String, VesselDetectionEvent> small;
    private KeyValueStore<String, PendingCluster> pending;

    public PassClusterProcessor(VesselTrackingProperties props) {
        this.props = props;
        this.cfg = props.smallCraft();
    }

    @Override
    public void init(ProcessorContext<String, VesselDetectionEvent> context) {
        this.context = context;
        this.small = context.getStateStore(SMALL_STORE);
        this.pending = context.getStateStore(PENDING_STORE);
        context.schedule(props.punctuateInterval(), PunctuationType.WALL_CLOCK_TIME, this::countDue);
    }

    @Override
    public void process(Record<String, VesselDetectionEvent> record) {
        VesselDetectionEvent d = record.value();
        if (cfg.isSmall(d.lengthM())) {
            small.put(record.key(), d, d.detectedAt().toEpochMilli());
        } else if (cfg.isLarge(d.lengthM())) {
            long due = context.currentSystemTimeMs() + cfg.settle().toMillis();
            pending.put(d.detectionId(), new PendingCluster(d, record.key(), due));
        }
    }

    void countDue(long now) {
        List<KeyValue<String, PendingCluster>> due = new ArrayList<>();
        try (KeyValueIterator<String, PendingCluster> it = pending.all()) {
            it.forEachRemaining(kv -> {
                if (kv.value.dueAtMillis() <= now) {
                    due.add(kv);
                }
            });
        }
        for (KeyValue<String, PendingCluster> kv : due) {
            VesselDetectionEvent large = kv.value.large();
            int count = countAlongside(kv.value.cell(), large);
            if (count > 0) {
                VesselDetectionEvent derived = large.withSmallCraftAlongside(count);
                context.forward(new Record<>(derived.detectionId(), derived, large.detectedAt().toEpochMilli()));
            }
            pending.delete(kv.key);
        }
    }

    private int countAlongside(String cell, VesselDetectionEvent large) {
        long t = large.detectedAt().toEpochMilli();
        int count = 0;
        try (WindowStoreIterator<VesselDetectionEvent> it = small.fetch(cell,
                Instant.ofEpochMilli(t - SAME_IMAGE_MILLIS), Instant.ofEpochMilli(t + SAME_IMAGE_MILLIS))) {
            while (it.hasNext()) {
                VesselDetectionEvent s = it.next().value;
                boolean samePass = large.sweepId() == null || large.sweepId().equals(s.sweepId());
                if (samePass && GeoCells.distanceMeters(large.lat(), large.lon(), s.lat(), s.lon())
                        <= cfg.alongsideMeters()) {
                    count++;
                }
            }
        }
        return count;
    }
}
