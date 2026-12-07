-- Derived SMALL_CRAFT_ALONGSIDE detections: how many small targets were next to the vessel in one image.
ALTER TABLE detections
    ADD COLUMN small_craft_alongside INTEGER;
