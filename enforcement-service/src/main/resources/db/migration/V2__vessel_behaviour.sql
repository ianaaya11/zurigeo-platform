-- AIS behaviour evidence on vessel detections (declared ship type, speed, loitering duration).
-- Nullable: satellite detections don't carry them, and "unknown" must stay distinguishable from 0.
ALTER TABLE detections
    ADD COLUMN ship_type       INTEGER,
    ADD COLUMN speed_knots     DOUBLE PRECISION,
    ADD COLUMN loiter_minutes  INTEGER;
