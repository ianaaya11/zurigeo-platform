package com.zurigeo.vessel.correlation;

import com.zurigeo.events.VesselDetectionEvent;

/** A detection waiting for the AIS feed to cover its time window. */
public record PendingDetection(VesselDetectionEvent detection, String cell, long receivedAtMillis) {}
