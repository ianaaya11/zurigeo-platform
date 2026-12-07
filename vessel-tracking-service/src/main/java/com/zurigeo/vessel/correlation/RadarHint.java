package com.zurigeo.vessel.correlation;

import com.zurigeo.events.RadarTrackPoint;

/** A radar-only track point, with the AIS vessel it coincided with (null if none). */
public record RadarHint(RadarTrackPoint point, String nearMmsi) {}
