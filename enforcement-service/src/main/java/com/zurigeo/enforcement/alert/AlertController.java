package com.zurigeo.enforcement.alert;

import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import com.zurigeo.enforcement.live.LiveEvents;

import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.zurigeo.enforcement.alert.AlertDtos.ActionView;
import com.zurigeo.enforcement.alert.AlertDtos.AlertView;
import com.zurigeo.enforcement.alert.AlertDtos.TakeAction;
import com.zurigeo.enforcement.common.Domain;
import com.zurigeo.enforcement.security.CurrentUser;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/alerts")
public class AlertController {

    private final AlertService service;
    private final LiveEvents live;

    public AlertController(AlertService service, LiveEvents live) {
        this.service = service;
        this.live = live;
    }

    @GetMapping
    public PagedModel<AlertView> list(@RequestParam(required = false) Domain domain,
                                      @RequestParam(required = false) AlertStatus status,
                                      @RequestParam(required = false) Severity severity,
                                      @PageableDefault(size = 20, sort = "lastSeen", direction = Sort.Direction.DESC)
                                      Pageable pageable) {
        return new PagedModel<>(service.search(domain, status, severity, pageable).map(AlertView::of));
    }

    /**
     * Live feed for the dashboard: server-sent events named {@code alert} (an AlertEvent) and
     * {@code case} (a CaseEvent), plus keep-alive comments.
     */
    @GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() {
        return live.subscribe();
    }

    @GetMapping("/{id}")
    public AlertView get(@PathVariable long id) {
        return AlertView.of(service.get(id));
    }

    /** The append-only audit trail for one alert. */
    @GetMapping("/{id}/actions")
    public List<ActionView> actions(@PathVariable long id) {
        return service.history(id).stream().map(ActionView::of).toList();
    }

    /** ACKNOWLEDGE | RESOLVE | REOPEN (analyst or admin; enforced in SecurityConfig). */
    @PostMapping("/{id}/actions")
    public AlertView act(@PathVariable long id, @Valid @RequestBody TakeAction req, Authentication auth) {
        return AlertView.of(service.act(id, req.action(), req.note(), CurrentUser.from(auth).name()));
    }
}
