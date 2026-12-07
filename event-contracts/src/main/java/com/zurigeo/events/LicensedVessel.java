package com.zurigeo.events;

import java.time.LocalDate;

/** An entry in the licensed-vessel register. Being on the register implies a fishing vessel. */
public record LicensedVessel(
        String mmsi,
        String vesselName,
        String licenceNumber,
        String gear,
        LocalDate validFrom,
        LocalDate validTo) {

    public boolean validOn(LocalDate day) {
        return !validFrom.isAfter(day) && (validTo == null || !validTo.isBefore(day));
    }
}
