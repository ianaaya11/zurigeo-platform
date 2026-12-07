package com.zurigeo.vessel.correlation;

import com.zurigeo.events.VesselDetectionEvent;

/**
 * A detection after AIS correlation, before the licence lookup.
 *
 * @param aisMatched    true = matched, false = AIS data covered the window and nothing matched
 *                      ("dark"), null = AIS coverage unavailable ("unknown")
 * @param fishingVessel from the matched AIS ship type; null when unknown
 */
public record Correlated(VesselDetectionEvent detection, Boolean aisMatched, String mmsi, Boolean fishingVessel) {}
