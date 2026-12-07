package com.zurigeo.enforcement.alert;

import com.zurigeo.enforcement.common.Domain;

public enum AlertType {
    // MINING
    UNLICENSED_MINING(Domain.MINING),
    EXPIRED_LICENCE(Domain.MINING),
    // FISHING: "dark" means no AIS match, which is a lead, never proof of illegality
    DARK_VESSEL_IEZ(Domain.FISHING),
    DARK_VESSEL_MPA(Domain.FISHING),
    DARK_VESSEL_EEZ(Domain.FISHING),
    UNLICENSED_VESSEL(Domain.FISHING),
    /** Large vessel in a restricted zone, but no AIS data to compare against (coverage gap). */
    AIS_UNKNOWN_RESTRICTED(Domain.FISHING),
    /** Hours at fishing speed inside the IEZ or an MPA, whatever ship type the vessel declares. */
    LOITERING_RESTRICTED(Domain.FISHING),
    /** Two vessels slow and alongside each other for hours at sea: possible transshipment. */
    ENCOUNTER_AT_SEA(Domain.FISHING),
    /** Small craft alongside a large vessel in one image: possible transfer of catch to canoes (saiko). */
    SAIKO_SUSPECTED(Domain.FISHING),
    CLOSED_SEASON_ACTIVITY(Domain.FISHING);

    private final Domain domain;

    AlertType(Domain domain) {
        this.domain = domain;
    }

    public Domain domain() {
        return domain;
    }
}
