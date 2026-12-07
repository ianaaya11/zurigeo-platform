package com.zurigeo.vessel.correlation;

import java.time.Instant;

import org.apache.kafka.streams.processor.api.Processor;
import org.apache.kafka.streams.processor.api.ProcessorContext;
import org.apache.kafka.streams.processor.api.Record;
import org.apache.kafka.streams.state.WindowStore;
import org.apache.kafka.streams.state.WindowStoreIterator;

import com.zurigeo.events.AisPosition;
import com.zurigeo.vessel.VesselTrackingProperties;

/**
 * First half of encounter detection. Runs on the by-cell AIS stream the correlation already uses, so
 * it costs no extra repartition: every report arrives in its own cell and in each neighbour cell it
 * is near. SLOW reports are kept in a window store per cell, by report time.
 *
 * <p>Each report is compared with every other vessel's reports within {@code maxSkew} of it, in
 * either direction. Keeping history (not just each vessel's latest report) matters: vessels are
 * keyed differently upstream, so one vessel's reports can be processed long before the other's.
 *
 * <p>Only the report's HOME cell compares; the neighbour's report is guaranteed to be there too (it
 * was fanned out), so a report yields each contact once, not once per cell. Output is keyed by
 * vessel pair for {@link EncounterProcessor}.
 */
public class ProximityProcessor implements Processor<String, CellInput, String, Contact> {

    public static final String STORE = "proximity-ais";

    private final VesselTrackingProperties.Encounter cfg;
    private final GeoCells cells;
    private ProcessorContext<String, Contact> context;
    private WindowStore<String, AisPosition> slowReports;

    public ProximityProcessor(VesselTrackingProperties props) {
        this.cfg = props.encounter();
        this.cells = new GeoCells(props.cellDegrees());
    }

    @Override
    public void init(ProcessorContext<String, Contact> context) {
        this.context = context;
        this.slowReports = context.getStateStore(STORE);
    }

    @Override
    public void process(Record<String, CellInput> record) {
        AisPosition a = record.value().ais();
        if (a == null || a.speedKnots() == null || a.speedKnots() > cfg.maxSpeedKnots()) {
            return;                                     // radar detection, or under way: not a meeting candidate
        }
        String cell = record.key();
        long t = a.timestamp().toEpochMilli();
        slowReports.put(cell, a, t);
        if (!cell.equals(cells.cellOf(a.lat(), a.lon()))) {
            return;                                     // fanned-out copy: only stored
        }
        long skew = cfg.maxSkew().toMillis();
        try (WindowStoreIterator<AisPosition> it = slowReports.fetch(cell, Instant.ofEpochMilli(t - skew),
                Instant.ofEpochMilli(t + skew))) {
            while (it.hasNext()) {
                AisPosition q = it.next().value;
                if (q.mmsi().equals(a.mmsi())) {
                    continue;
                }
                double d = GeoCells.distanceMeters(a.lat(), a.lon(), q.lat(), q.lon());
                if (d <= cfg.maxDistanceMeters()) {
                    Contact c = Contact.of(a, q, d);
                    context.forward(new Record<>(c.pairKey(), c, record.timestamp()));
                }
            }
        }
    }
}
