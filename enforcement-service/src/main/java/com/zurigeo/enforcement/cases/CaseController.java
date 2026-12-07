package com.zurigeo.enforcement.cases;

import java.net.URI;
import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.zurigeo.enforcement.cases.CaseDtos.Assign;
import com.zurigeo.enforcement.cases.CaseDtos.CaseView;
import com.zurigeo.enforcement.cases.CaseDtos.ChangeStatus;
import com.zurigeo.enforcement.cases.CaseDtos.HistoryView;
import com.zurigeo.enforcement.cases.CaseDtos.OpenCase;
import com.zurigeo.enforcement.common.Domain;
import com.zurigeo.enforcement.security.CurrentUser;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/cases")
public class CaseController {

    private final CaseService service;

    public CaseController(CaseService service) {
        this.service = service;
    }

    /** Analyst or admin (SecurityConfig). */
    @PostMapping
    public ResponseEntity<CaseView> open(@Valid @RequestBody OpenCase req, Authentication auth) {
        EnforcementCase c = service.open(req.alertId(), req.title(), req.notes(), CurrentUser.from(auth));
        return ResponseEntity.created(URI.create("/api/cases/" + c.getId())).body(CaseView.of(c));
    }

    /** {@code mine=true} lists the caller's assigned cases. */
    @GetMapping
    public PagedModel<CaseView> list(@RequestParam(required = false) Domain domain,
                                     @RequestParam(required = false) CaseStatus status,
                                     @RequestParam(required = false) String assignee,
                                     @RequestParam(defaultValue = "false") boolean mine,
                                     @PageableDefault(size = 20, sort = "updatedAt", direction = Sort.Direction.DESC)
                                     Pageable pageable, Authentication auth) {
        String who = mine ? CurrentUser.from(auth).name() : assignee;
        return new PagedModel<>(service.search(domain, status, who, pageable).map(CaseView::of));
    }

    @GetMapping("/{id}")
    public CaseView get(@PathVariable long id) {
        return CaseView.of(service.get(id));
    }

    @GetMapping("/{id}/history")
    public List<HistoryView> history(@PathVariable long id) {
        return service.history(id).stream().map(HistoryView::of).toList();
    }

    /** Admin only (SecurityConfig). */
    @PostMapping("/{id}/assign")
    public CaseView assign(@PathVariable long id, @Valid @RequestBody Assign req, Authentication auth) {
        return CaseView.of(service.assign(id, req.assignee(), req.note(), CurrentUser.from(auth)));
    }

    /** Any authenticated user; officers only on cases assigned to them (CaseService). */
    @PostMapping("/{id}/status")
    public CaseView changeStatus(@PathVariable long id, @Valid @RequestBody ChangeStatus req, Authentication auth) {
        return CaseView.of(service.changeStatus(id, req.status(), req.note(), CurrentUser.from(auth)));
    }
}
