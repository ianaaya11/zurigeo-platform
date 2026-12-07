package com.zurigeo.vessel.correlation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import com.zurigeo.vessel.VesselTrackingProperties;

/**
 * Everything known about one pair of vessels' contacts. Contacts arrive in NO particular order: a pair
 * straddling a cell border gets them from two cells, which may sit on different partitions processed at
 * different times. So the state keeps the contact times themselves (one per minute, for a day) and works
 * out the continuous stretch each new contact belongs to, instead of assuming time only moves forward.
 *
 * @param minutes  sorted, distinct contact times truncated to the minute
 * @param emitted  stretches already reported, as [start, end] pairs; a stretch overlapping one is not
 *                 reported again (it only widens the recorded one)
 */
public record EncounterState(List<Long> minutes, List<List<Long>> emitted, int contacts, double sumLat,
                             double sumLon, double closestMeters, Integer shipTypeA, Integer shipTypeB,
                             Double lengthA, Double lengthB) {

    static final long MINUTE = 60_000;
    static final long KEEP = 24 * 60 * MINUTE;

    /** A continuous stretch of contacts (no gap longer than maxGap). */
    public record Stretch(long startMillis, long endMillis, int contacts) {
        long durationMillis() {
            return endMillis - startMillis;
        }
    }

    public static EncounterState empty() {
        return new EncounterState(List.of(), List.of(), 0, 0, 0, Double.MAX_VALUE, null, null, null, null);
    }

    /** The state with this contact added (unchanged if that minute is already known). */
    public EncounterState add(Contact c) {
        long m = c.timeMillis() / MINUTE * MINUTE;
        int at = Collections.binarySearch(minutes, m);
        if (at >= 0) {
            return this;
        }
        List<Long> ms = new ArrayList<>(minutes);
        ms.add(-at - 1, m);
        long cutoff = ms.getLast() - KEEP;
        ms.removeIf(x -> x < cutoff);
        List<List<Long>> em = new ArrayList<>(emitted);
        em.removeIf(iv -> iv.get(1) < cutoff);
        return new EncounterState(ms, em, contacts + 1, sumLat + c.lat(), sumLon + c.lon(),
                Math.min(closestMeters, c.distanceMeters()),
                c.shipTypeA() != null ? c.shipTypeA() : shipTypeA, c.shipTypeB() != null ? c.shipTypeB() : shipTypeB,
                c.lengthA() != null ? c.lengthA() : lengthA, c.lengthB() != null ? c.lengthB() : lengthB);
    }

    public boolean knows(Contact c) {
        return Collections.binarySearch(minutes, c.timeMillis() / MINUTE * MINUTE) >= 0;
    }

    /** The continuous stretch around the given time. */
    public Stretch stretchAround(long timeMillis, long maxGapMillis) {
        long m = timeMillis / MINUTE * MINUTE;
        int i = Collections.binarySearch(minutes, m);
        if (i < 0) {
            throw new IllegalArgumentException("not a known contact minute");
        }
        int lo = i;
        while (lo > 0 && minutes.get(lo) - minutes.get(lo - 1) <= maxGapMillis) {
            lo--;
        }
        int hi = i;
        while (hi < minutes.size() - 1 && minutes.get(hi + 1) - minutes.get(hi) <= maxGapMillis) {
            hi++;
        }
        return new Stretch(minutes.get(lo), minutes.get(hi), hi - lo + 1);
    }

    /**
     * The stretch around this contact, if it qualifies and hasn't been reported, plus the state recording
     * it. A stretch overlapping a reported one just widens that record.
     */
    public Optional<Stretch> toReport(long timeMillis, VesselTrackingProperties.Encounter cfg) {
        Stretch s = stretchAround(timeMillis, cfg.maxGap().toMillis());
        boolean qualifies = s.durationMillis() >= cfg.minDuration().toMillis() && s.contacts() >= cfg.minContacts();
        boolean reported = emitted.stream().anyMatch(iv -> iv.get(0) <= s.endMillis() && s.startMillis() <= iv.get(1));
        return qualifies && !reported ? Optional.of(s) : Optional.empty();
    }

    /** Records a stretch as reported, merging it with any reported stretch it overlaps. */
    public EncounterState withReported(Stretch s) {
        long start = s.startMillis();
        long end = s.endMillis();
        List<List<Long>> em = new ArrayList<>();
        for (List<Long> iv : emitted) {
            if (iv.get(0) <= end && start <= iv.get(1)) {
                start = Math.min(start, iv.get(0));
                end = Math.max(end, iv.get(1));
            } else {
                em.add(iv);
            }
        }
        em.add(List.of(start, end));
        return new EncounterState(minutes, em, contacts, sumLat, sumLon, closestMeters, shipTypeA, shipTypeB,
                lengthA, lengthB);
    }

    /** A stretch that overlaps a reported one widens it, so it isn't reported a second time later. */
    public EncounterState widenReported(long timeMillis, long maxGapMillis) {
        Stretch s = stretchAround(timeMillis, maxGapMillis);
        boolean overlaps = emitted.stream().anyMatch(iv -> iv.get(0) <= s.endMillis() && s.startMillis() <= iv.get(1));
        return overlaps ? withReported(s) : this;
    }

    public long lastMillis() {
        return minutes.isEmpty() ? 0 : minutes.getLast();
    }

    public double centroidLat() {
        return sumLat / contacts;
    }

    public double centroidLon() {
        return sumLon / contacts;
    }
}
