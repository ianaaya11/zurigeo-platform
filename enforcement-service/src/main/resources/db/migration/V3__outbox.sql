-- Transactional outbox: events are written in the same transaction as the change they describe,
-- then relayed to Kafka. Nothing is lost if the broker is down at commit time.
CREATE TABLE outbox (
    id            BIGSERIAL PRIMARY KEY,
    topic         TEXT        NOT NULL,
    message_key   TEXT        NOT NULL,
    payload       TEXT        NOT NULL,            -- JSON, exactly as it will be published
    event_type    TEXT        NOT NULL,            -- e.g. AlertEvent:RAISED, for operators reading the table
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    published_at  TIMESTAMPTZ,
    attempts      INTEGER     NOT NULL DEFAULT 0,
    last_error    TEXT
);
-- The relay only ever scans unpublished rows, in insertion order.
CREATE INDEX idx_outbox_pending ON outbox (id) WHERE published_at IS NULL;
CREATE INDEX idx_outbox_published ON outbox (published_at) WHERE published_at IS NOT NULL;
