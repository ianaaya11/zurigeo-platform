package com.zurigeo.enforcement.zone;

import java.time.LocalDate;
import java.util.List;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.zurigeo.enforcement.common.ConflictException;
import com.zurigeo.enforcement.common.Domain;
import com.zurigeo.enforcement.common.Geo;
import com.zurigeo.enforcement.common.NotFoundException;
import com.zurigeo.enforcement.zone.ZoneDtos.CoverageView;
import com.zurigeo.enforcement.zone.ZoneDtos.CreateZone;
import com.zurigeo.enforcement.zone.ZoneDtos.ZoneSummary;

@Service
@Transactional(readOnly = true)
public class ZoneService {

    private final ZoneRepository zones;

    public ZoneService(ZoneRepository zones) {
        this.zones = zones;
    }

    @Transactional
    public Zone create(CreateZone req) {
        if (zones.existsByCode(req.code())) {
            throw new ConflictException("Zone " + req.code() + " already exists");
        }
        return zones.save(new Zone(req.code(), req.name(), req.type(), req.holder(), req.category(), req.status(),
                req.validFrom(), req.validTo(), Geo.multiPolygonFromGeoJson(req.geometry())));
    }

    public Zone get(long id) {
        return zones.findById(id).orElseThrow(() -> new NotFoundException("Zone", id));
    }

    public Page<Zone> search(Domain domain, ZoneType type, Pageable pageable) {
        return zones.search(domain, type, pageable);
    }

    public List<Zone> covering(Domain domain, double lat, double lon) {
        Geo.requireLatLon(lat, lon);
        return zones.findCovering(domain.name(), lat, lon);
    }

    /** "Which zones cover this spot, and were they in force during the window?" (window defaults to today). */
    public CoverageView coverage(Domain domain, double lat, double lon, LocalDate from, LocalDate to) {
        LocalDate start = from != null ? from : LocalDate.now();
        LocalDate end = to != null ? to : start;
        List<ZoneSummary> found = covering(domain, lat, lon).stream()
                .map(z -> new ZoneSummary(z.getId(), z.getCode(), z.getName(), z.getType(), z.getStatus(),
                        z.inForceDuring(start, end)))
                .toList();
        return new CoverageView(lat, lon, domain, start, end, found);
    }
}
