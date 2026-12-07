-- Track shape of a loitering vessel, and the other vessel in an at-sea encounter.
ALTER TABLE detections
    ADD COLUMN track_pattern      TEXT,                -- STATIONARY | MANOEUVRING | STRAIGHT
    ADD COLUMN partner_mmsi       TEXT,
    ADD COLUMN partner_ship_type  INTEGER;

CREATE INDEX idx_detections_partner_mmsi ON detections (partner_mmsi) WHERE partner_mmsi IS NOT NULL;
