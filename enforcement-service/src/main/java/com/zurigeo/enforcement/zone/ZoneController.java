package com.zurigeo.enforcement.zone;

import java.net.URI;
import java.time.LocalDate;

import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.zurigeo.enforcement.common.Domain;
import com.zurigeo.enforcement.zone.ZoneDtos.CoverageView;
import com.zurigeo.enforcement.zone.ZoneDtos.CreateZone;
import com.zurigeo.enforcement.zone.ZoneDtos.ZoneView;

import jakarta.validation.Valid;

/** Legal boundaries: mining licences, EEZ, Inshore Exclusive Zone, MPAs, closed seasons. */
@RestController
@RequestMapping("/api/zones")
public class ZoneController {

    private final ZoneService service;

    public ZoneController(ZoneService service) {
        this.service = service;
    }

    @PostMapping
    public ResponseEntity<ZoneView> create(@Valid @RequestBody CreateZone req) {
        Zone z = service.create(req);
        return ResponseEntity.created(URI.create("/api/zones/" + z.getId())).body(ZoneView.of(z));
    }

    @GetMapping
    public PagedModel<ZoneView> list(@RequestParam(required = false) Domain domain,
                                     @RequestParam(required = false) ZoneType type,
                                     @PageableDefault(size = 20, sort = "code") Pageable pageable) {
        return new PagedModel<>(service.search(domain, type, pageable).map(ZoneView::of));
    }

    @GetMapping("/{id}")
    public ZoneView get(@PathVariable long id) {
        return ZoneView.of(service.get(id));
    }

    @GetMapping("/coverage")
    public CoverageView coverage(@RequestParam Domain domain, @RequestParam double lat, @RequestParam double lon,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return service.coverage(domain, lat, lon, from, to);
    }
}
