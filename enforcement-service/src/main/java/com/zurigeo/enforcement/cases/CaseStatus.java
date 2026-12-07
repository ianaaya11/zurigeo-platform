package com.zurigeo.enforcement.cases;

import java.util.EnumSet;
import java.util.Set;

/**
 * Case lifecycle: REPORTED -> VERIFIED -> ACTIONED -> CLOSED, with DISMISSED (false positive /
 * not actionable) possible until action has been taken. CLOSED and DISMISSED are terminal.
 */
public enum CaseStatus {
    REPORTED, VERIFIED, ACTIONED, CLOSED, DISMISSED;

    public Set<CaseStatus> next() {
        return switch (this) {
            case REPORTED -> EnumSet.of(VERIFIED, DISMISSED);
            case VERIFIED -> EnumSet.of(ACTIONED, DISMISSED);
            case ACTIONED -> EnumSet.of(CLOSED);
            case CLOSED, DISMISSED -> EnumSet.noneOf(CaseStatus.class);
        };
    }

    public boolean canMoveTo(CaseStatus target) {
        return next().contains(target);
    }

    public boolean isTerminal() {
        return next().isEmpty();
    }
}
