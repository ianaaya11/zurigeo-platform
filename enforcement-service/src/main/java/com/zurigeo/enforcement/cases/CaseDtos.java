package com.zurigeo.enforcement.cases;

import java.time.Instant;

import com.zurigeo.enforcement.common.Domain;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class CaseDtos {

    private CaseDtos() {}

    public record OpenCase(@NotNull Long alertId, @Size(max = 300) String title, @Size(max = 4000) String notes) {}

    public record Assign(@NotBlank @Size(max = 200) String assignee, @Size(max = 2000) String note) {}

    public record ChangeStatus(@NotNull CaseStatus status, @Size(max = 2000) String note) {}

    public record CaseView(long id, Long alertId, Domain domain, String title, String region, String district,
                           Double lat, Double lon, CaseStatus status, String assignee, String notes,
                           String createdBy, Instant createdAt, Instant updatedAt, long version) {

        static CaseView of(EnforcementCase c) {
            return new CaseView(c.getId(), c.getAlertId(), c.getDomain(), c.getTitle(), c.getRegion(),
                    c.getDistrict(), c.getLat(), c.getLon(), c.getStatus(), c.getAssignee(), c.getNotes(),
                    c.getCreatedBy(), c.getCreatedAt(), c.getUpdatedAt(), c.getVersion());
        }
    }

    public record HistoryView(long id, String eventType, CaseStatus fromStatus, CaseStatus toStatus,
                              String assignee, String note, String actor, Instant createdAt) {

        static HistoryView of(CaseHistory h) {
            return new HistoryView(h.getId(), h.getEventType(), h.getFromStatus(), h.getToStatus(), h.getAssignee(),
                    h.getNote(), h.getActor(), h.getCreatedAt());
        }
    }
}
