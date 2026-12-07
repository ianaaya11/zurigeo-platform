package com.zurigeo.vessel.correlation;

import com.zurigeo.events.VesselDetectionEvent;

/** A large radar target waiting for the rest of its pass before its small craft are counted. */
public record PendingCluster(VesselDetectionEvent large, String cell, long dueAtMillis) {}
