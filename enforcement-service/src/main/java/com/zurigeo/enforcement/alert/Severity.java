package com.zurigeo.enforcement.alert;

/** Ordered lowest to highest, so compareTo works for escalation. */
public enum Severity {
    LOW, MEDIUM, HIGH;

    public Severity next() {
        return this == HIGH ? HIGH : values()[ordinal() + 1];
    }
}
