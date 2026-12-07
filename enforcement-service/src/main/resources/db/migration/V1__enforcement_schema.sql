-- Enforcement bounded context, shared by both domains (MINING | FISHING):
-- legal zones (spatial), screened detections, alerts, cases, append-only audit.
CREATE EXTENSION IF NOT EXISTS postgis;

-- Legal boundaries. Mining licences are PERMITS (activity inside is allowed); EEZ / IEZ / MPA /
-- closed seasons are fishing RESTRICTIONS. Validity is judged against a detection's IMAGERY window,
-- not today. A closed season is a zone whose valid_from..valid_to is the season.
CREATE TABLE zones (
    id           BIGSERIAL PRIMARY KEY,
    code         TEXT        NOT NULL UNIQUE,          -- licence number, 'GH-IEZ', ...
    name         TEXT        NOT NULL,
    domain       TEXT        NOT NULL CHECK (domain IN ('MINING', 'FISHING')),
    zone_type    TEXT        NOT NULL,                 -- MINING_LICENCE | EEZ | INSHORE_EXCLUSIVE_ZONE | MARINE_PROTECTED_AREA | CLOSED_SEASON
    holder       TEXT,
    category     TEXT,                                 -- SMALL_SCALE / LARGE_SCALE, gear class, ...
    status       TEXT        NOT NULL,                 -- ACTIVE | SUSPENDED | REVOKED | EXPIRED
    valid_from   DATE        NOT NULL,
    valid_to     DATE,
    geometry     geometry(MultiPolygon, 4326) NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (valid_to IS NULL OR valid_to >= valid_from)
);
CREATE INDEX idx_zones_geometry ON zones USING GIST (geometry);
CREATE INDEX idx_zones_domain_type ON zones (domain, zone_type);

-- Alerts: one row per deduplicated hotspot (domain + type + grid cell). Repeat detections bump
-- occurrences / last_seen and can escalate severity.
CREATE TABLE alerts (
    id           BIGSERIAL PRIMARY KEY,
    alert_key    TEXT        NOT NULL UNIQUE,
    domain       TEXT        NOT NULL CHECK (domain IN ('MINING', 'FISHING')),
    type         TEXT        NOT NULL,                 -- UNLICENSED_MINING | EXPIRED_LICENCE | DARK_VESSEL_IEZ | ...
    severity     TEXT        NOT NULL,                 -- HIGH | MEDIUM | LOW
    status       TEXT        NOT NULL DEFAULT 'OPEN',  -- OPEN | ACKNOWLEDGED | RESOLVED
    region       TEXT,
    district     TEXT,
    lat          DOUBLE PRECISION,
    lon          DOUBLE PRECISION,
    zone_id      BIGINT REFERENCES zones(id) ON DELETE SET NULL,
    message      TEXT        NOT NULL,
    occurrences  INTEGER     NOT NULL DEFAULT 1,
    first_seen   TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_seen    TIMESTAMPTZ NOT NULL DEFAULT now(),
    version      BIGINT      NOT NULL DEFAULT 0
);
CREATE INDEX idx_alerts_status ON alerts (status, severity, last_seen DESC);
CREATE INDEX idx_alerts_domain ON alerts (domain, last_seen DESC);

-- Every detection received, with the screening verdict. detection_id makes ingestion idempotent.
CREATE TABLE detections (
    id               BIGSERIAL PRIMARY KEY,
    detection_id     TEXT        NOT NULL UNIQUE,
    sweep_id         TEXT,
    domain           TEXT        NOT NULL CHECK (domain IN ('MINING', 'FISHING')),
    detected_at      TIMESTAMPTZ NOT NULL,
    imagery_start    DATE        NOT NULL,
    imagery_end      DATE        NOT NULL,
    location         geometry(Point, 4326) NOT NULL,
    area_km2         DOUBLE PRECISION NOT NULL,
    region           TEXT,
    district         TEXT,
    kind             TEXT        NOT NULL,
    confidence       DOUBLE PRECISION NOT NULL,
    -- vessel evidence (FISHING only; NULL = unknown, which is not the same as false)
    mmsi             TEXT,
    ais_matched      BOOLEAN,
    vessel_length_m  DOUBLE PRECISION,
    vessel_licensed  BOOLEAN,
    vessel_source    TEXT,
    outcome          TEXT        NOT NULL,             -- LOW_CONFIDENCE | LICENSED | NOT_FLAGGED | OUTSIDE_JURISDICTION | FLAGGED
    zone_id          BIGINT REFERENCES zones(id)  ON DELETE SET NULL,
    alert_id         BIGINT REFERENCES alerts(id) ON DELETE SET NULL,
    processed_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_detections_location ON detections USING GIST (location);
CREATE INDEX idx_detections_outcome ON detections (domain, outcome, detected_at DESC);
CREATE INDEX idx_detections_alert ON detections (alert_id);

-- Append-only audit of every alert decision.
CREATE TABLE alert_actions (
    id           BIGSERIAL PRIMARY KEY,
    alert_id     BIGINT      NOT NULL REFERENCES alerts(id) ON DELETE CASCADE,
    action       TEXT        NOT NULL,                 -- RAISED | ESCALATED | ACKNOWLEDGE | RESOLVE | REOPEN
    from_status  TEXT,
    to_status    TEXT        NOT NULL,
    note         TEXT,
    actor        TEXT        NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_alert_actions_alert ON alert_actions (alert_id, created_at);

-- Enforcement cases (field investigations). At most one case per alert.
CREATE TABLE cases (
    id          BIGSERIAL PRIMARY KEY,
    alert_id    BIGINT UNIQUE REFERENCES alerts(id) ON DELETE SET NULL,
    domain      TEXT        NOT NULL CHECK (domain IN ('MINING', 'FISHING')),
    title       TEXT        NOT NULL,
    region      TEXT,
    district    TEXT,
    lat         DOUBLE PRECISION,
    lon         DOUBLE PRECISION,
    status      TEXT        NOT NULL DEFAULT 'REPORTED', -- REPORTED | VERIFIED | ACTIONED | CLOSED | DISMISSED
    assignee    TEXT,
    notes       TEXT,
    created_by  TEXT        NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    version     BIGINT      NOT NULL DEFAULT 0
);
CREATE INDEX idx_cases_status ON cases (status, updated_at DESC);
CREATE INDEX idx_cases_assignee ON cases (assignee);

-- Append-only case history (opened, assigned, every status transition).
CREATE TABLE case_history (
    id           BIGSERIAL PRIMARY KEY,
    case_id      BIGINT      NOT NULL REFERENCES cases(id) ON DELETE CASCADE,
    event_type   TEXT        NOT NULL,                 -- OPENED | ASSIGNED | STATUS_CHANGED
    from_status  TEXT,
    to_status    TEXT,
    assignee     TEXT,
    note         TEXT,
    actor        TEXT        NOT NULL,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_case_history_case ON case_history (case_id, created_at);

-- The audit logs are immutable BY DESIGN: enforce it in the database, not just in application code,
-- so no future code path (or ad-hoc SQL) can quietly rewrite an enforcement decision.
-- (ON DELETE CASCADE from the parent still fires the trigger, so parents are effectively undeletable
-- once audited. That is intentional: alerts and cases are closed, never deleted.)
CREATE FUNCTION reject_audit_mutation() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% is append-only: % is not allowed', TG_TABLE_NAME, TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER alert_actions_append_only BEFORE UPDATE OR DELETE ON alert_actions
    FOR EACH ROW EXECUTE FUNCTION reject_audit_mutation();
CREATE TRIGGER case_history_append_only BEFORE UPDATE OR DELETE ON case_history
    FOR EACH ROW EXECUTE FUNCTION reject_audit_mutation();
