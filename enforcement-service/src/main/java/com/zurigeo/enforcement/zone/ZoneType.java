package com.zurigeo.enforcement.zone;

import com.zurigeo.enforcement.common.Domain;

/**
 * What a zone means to screening. Mining zones are PERMITS (activity inside is allowed); fishing
 * zones are mostly RESTRICTIONS (activity inside is the problem). A closed season is just a
 * restricted zone whose validity window is the season, so it needs no special table.
 */
public enum ZoneType {
    /** Minerals Commission concession: mining inside, while in force, is licensed. */
    MINING_LICENCE(Domain.MINING),
    /** Ghana's Exclusive Economic Zone: our jurisdiction for fishing alerts. */
    EEZ(Domain.FISHING),
    /** Inshore Exclusive Zone: reserved for artisanal/canoe fishing, closed to industrial vessels. */
    INSHORE_EXCLUSIVE_ZONE(Domain.FISHING),
    /** Marine protected area (no-take). */
    MARINE_PROTECTED_AREA(Domain.FISHING),
    /** Annual closed season: validFrom..validTo are the season dates (re-entered every year). */
    CLOSED_SEASON(Domain.FISHING),
    /** Port approaches and anchorages: slow ships here are waiting to berth, so loitering is not a lead. */
    PORT_AREA(Domain.FISHING);

    private final Domain domain;

    ZoneType(Domain domain) {
        this.domain = domain;
    }

    public Domain domain() {
        return domain;
    }
}
