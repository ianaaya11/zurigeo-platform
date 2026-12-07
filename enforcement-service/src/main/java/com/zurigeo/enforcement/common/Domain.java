package com.zurigeo.enforcement.common;

import java.util.Locale;

/** One platform, two enforcement domains. */
public enum Domain {
    MINING, FISHING;

    public static Domain parse(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("domain is required (MINING | FISHING)");
        }
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("unknown domain: " + raw);
        }
    }
}
