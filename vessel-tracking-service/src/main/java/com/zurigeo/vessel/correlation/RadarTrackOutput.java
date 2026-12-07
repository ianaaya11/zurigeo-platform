package com.zurigeo.vessel.correlation;

import com.zurigeo.events.AisPosition;
import com.zurigeo.events.DetectionEvent;

/**
 * What an independent radar track produces: its position (under its radar identity) for the behaviour
 * rules, and now and then a dark-target detection. Exactly one is set.
 */
public record RadarTrackOutput(AisPosition position, DetectionEvent target) {}
