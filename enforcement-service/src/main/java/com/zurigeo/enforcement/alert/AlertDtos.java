yespackage com.zurigeo.enforcement.alert;

import java.time.Instant;

import com.zurigeo.enforcement.common.Domain;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public final class AlertDtos {

    private AlertDtos() {}

    public record AlertView(long id, String alertKey, Domain domain, AlertType type, Severity severity,
                            AlertStatus status, String region, String district, Double lat, Double lon,
                            Long zoneId, String message, int occurrences, Instant firstSeen, Instant lastSeen) {

        public static AlertView of(Alert a) {
            return new AlertView(a.getId(), a.getAlertKey(), a.getDomain(), a.getType(), a.getSeverity(),
                    a.getStatus(), a.getRegion(), a.getDistrict(), a.getLat(), a.getLon(),
                    a.getZone() == null ? null : a.getZone().getId(), a.getMessage(), a.getOccurrences(),
                    a.getFirstSeen(), a.getLastSeen());
        }
    }

    public record ActionView(long id, AlertActionType action, AlertStatus fromStatus, AlertStatus toStatus,
                             String note, String actor, Instant createdAt) {

        static ActionView of(AlertAction a) {
            return new ActionView(a.getId(), a.getAction(), a.getFromStatus(), a.getToStatus(), a.getNote(),
                    a.getActor(), a.getCreatedAt());
        }
    }

    /** A human decision: ACKNOWLEDGE, RESOLVE or REOPEN. */
    public record TakeAction(@NotNull AlertActionType action, @Size(max = 2000) String note) {}
}
