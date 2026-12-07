package com.zurigeo.enforcement.zone;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.zurigeo.enforcement.common.Domain;
import com.zurigeo.enforcement.common.Geo;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public final class ZoneDtos {

    private ZoneDtos() {}

    public record CreateZone(
            @NotBlank String code,
            @NotBlank String name,
            @NotNull ZoneType type,
            String holder,
            String category,
            @NotNull ZoneStatus status,
            @NotNull LocalDate validFrom,
            LocalDate validTo,
            @NotNull Map<String, Object> geometry) {}

    public record ZoneView(
            long id, String code, String name, Domain domain, ZoneType type, String holder, String category,
            ZoneStatus status, LocalDate validFrom, LocalDate validTo, Map<String, Object> geometry) {

        static ZoneView of(Zone z) {
            return new ZoneView(z.getId(), z.getCode(), z.getName(), z.getDomain(), z.getType(), z.getHolder(),
                    z.getCategory(), z.getStatus(), z.getValidFrom(), z.getValidTo(), Geo.toGeoJson(z.getGeometry()));
        }
    }

    /** Every zone of a domain covering a point, each flagged with whether it was in force during the window. */
    public record CoverageView(double lat, double lon, Domain domain, LocalDate from, LocalDate to,
                               List<ZoneSummary> zones) {}

    public record ZoneSummary(long id, String code, String name, ZoneType type, ZoneStatus status,
                              boolean inForceDuringWindow) {}
}
