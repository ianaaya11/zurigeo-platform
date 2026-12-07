package com.zurigeo.enforcement.alert;

import java.util.EnumSet;
import java.util.Set;

/**
 * Everything that can happen to an alert. RAISED / ESCALATED come from the system; the rest are
 * human decisions, each allowed only from certain statuses.
 */
public enum AlertActionType {
    RAISED(null, AlertStatus.OPEN, false),
    ESCALATED(null, null, false),
    ACKNOWLEDGE(EnumSet.of(AlertStatus.OPEN), AlertStatus.ACKNOWLEDGED, true),
    RESOLVE(EnumSet.of(AlertStatus.OPEN, AlertStatus.ACKNOWLEDGED), AlertStatus.RESOLVED, true),
    REOPEN(EnumSet.of(AlertStatus.ACKNOWLEDGED, AlertStatus.RESOLVED), AlertStatus.OPEN, true);

    private final Set<AlertStatus> allowedFrom;
    private final AlertStatus target;
    private final boolean manual;

    AlertActionType(Set<AlertStatus> allowedFrom, AlertStatus target, boolean manual) {
        this.allowedFrom = allowedFrom;
        this.target = target;
        this.manual = manual;
    }

    /** Can a person take this action on an alert currently in {@code current}? */
    public boolean allowedFrom(AlertStatus current) {
        return manual && allowedFrom.contains(current);
    }

    public AlertStatus target() {
        return target;
    }

    public boolean isManual() {
        return manual;
    }
}
