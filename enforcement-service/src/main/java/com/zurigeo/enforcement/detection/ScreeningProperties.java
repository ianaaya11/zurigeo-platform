package com.zurigeo.enforcement.detection;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Tunable screening thresholds.
 *
 * @param minConfidence       detections below this are recorded but never alerted on
 * @param miningHighAreaKm2   unlicensed disturbance at least this large is HIGH, smaller is MEDIUM
 * @param miningCellDegrees   alert dedup grid for mining (~1.1 km at 0.01 deg)
 * @param fishingCellDegrees  coarser grid for vessels, which move (~5.5 km at 0.05 deg)
 * @param escalateAfter       occurrences on one hotspot before severity steps up
 * @param industrialLengthM   vessels at least this long with unknown AIS status inside the IEZ or an
 *                            MPA are leads (the IEZ is reserved for artisanal canoes)
 * @param smallCraftMaxLengthM radar/optical targets shorter than this are canoe-sized. Canoes carry no
 *                            AIS, so "no AIS match" is expected of them and is not a lead by itself
 */
@ConfigurationProperties("zurigeo.screening")
public record ScreeningProperties(
        @DefaultValue("0.5") double minConfidence,
        @DefaultValue("0.05") double miningHighAreaKm2,
        @DefaultValue("0.01") double miningCellDegrees,
        @DefaultValue("0.05") double fishingCellDegrees,
        @DefaultValue("3") int escalateAfter,
        @DefaultValue("20") double industrialLengthM,
        @DefaultValue("15") double smallCraftMaxLengthM) {

    public ScreeningProperties {
        if (minConfidence < 0 || minConfidence > 1) {
            throw new IllegalStateException("zurigeo.screening.min-confidence must be within 0..1");
        }
        if (miningCellDegrees <= 0 || fishingCellDegrees <= 0) {
            throw new IllegalStateException("zurigeo.screening cell sizes must be positive");
        }
        if (smallCraftMaxLengthM > industrialLengthM) {
            throw new IllegalStateException("zurigeo.screening.small-craft-max-length-m must not exceed industrial-length-m");
        }
        if (escalateAfter < 2) {
            throw new IllegalStateException("zurigeo.screening.escalate-after must be at least 2");
        }
    }

    public static ScreeningProperties defaults() {
        return new ScreeningProperties(0.5, 0.05, 0.01, 0.05, 3, 20, 15);
    }
}
