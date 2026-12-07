package com.zurigeo.enforcement.detection;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.zurigeo.enforcement.common.Domain;
import com.zurigeo.enforcement.detection.DetectionDtos.DetectionView;
import com.zurigeo.events.DetectionEvent;

@RestController
@RequestMapping("/api/detections")
public class DetectionController {

    private final DetectionService service;

    public DetectionController(DetectionService service) {
        this.service = service;
    }

    /**
     * Screens a detection synchronously: same path as the Kafka listener. Useful for demos and
     * for analysts submitting a manual sighting (analyst or admin).
     */
    @PostMapping
    public DetectionView submit(@RequestBody DetectionEvent event) {
        return DetectionView.of(service.ingest(event));
    }

    @GetMapping
    public PagedModel<DetectionView> list(@RequestParam(required = false) Domain domain,
                                          @RequestParam(required = false) Outcome outcome,
                                          @RequestParam(required = false) Long alertId,
                                          @PageableDefault(size = 20, sort = "detectedAt", direction = Sort.Direction.DESC)
                                          Pageable pageable) {
        return new PagedModel<>(service.search(domain, outcome, alertId, pageable).map(DetectionView::of));
    }

    @GetMapping("/{id}")
    public DetectionView get(@PathVariable long id) {
        return DetectionView.of(service.get(id));
    }
}
