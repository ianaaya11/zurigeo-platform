-- Coastal radar: vessels identified by a radar track (station/track) instead of an MMSI.
ALTER TABLE detections
    ADD COLUMN track_id          TEXT,
    ADD COLUMN partner_track_id  TEXT,
    ADD COLUMN partner_length_m  DOUBLE PRECISION;

CREATE INDEX idx_detections_track_id ON detections (track_id) WHERE track_id IS NOT NULL;
