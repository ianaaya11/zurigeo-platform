package com.zurigeo.enforcement.security;

import java.util.Locale;

/** Ordered lowest to highest privilege. Mirrors the Python app's user | analyst | admin roles. */
public enum Role {
    OFFICER, ANALYST, ADMIN;

    public static Role parse(String raw) {
        if (raw == null) {
            return OFFICER;
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "ADMIN" -> ADMIN;
            case "ANALYST" -> ANALYST;
            default -> OFFICER;   // 'user' / 'officer' / unknown -> least privilege
        };
    }
}
