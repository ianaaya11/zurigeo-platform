package com.zurigeo.enforcement.detection;

import com.zurigeo.enforcement.alert.AlertType;
import com.zurigeo.enforcement.alert.Severity;
import com.zurigeo.enforcement.zone.Zone;

/**
 * Result of screening one detection. When {@link #outcome()} is FLAGGED, the alert fields are set.
 *
 * @param zone the zone that decided the verdict (licence, IEZ, ...), if any
 */
public record Verdict(Outcome outcome, AlertType alertType, Severity severity, String alertKey, Zone zone,
                      String message) {

    static Verdict noAlert(Outcome outcome, Zone zone, String message) {
        return new Verdict(outcome, null, null, null, zone, message);
    }

    public boolean raisesAlert() {
        return outcome == Outcome.FLAGGED;
    }
}
