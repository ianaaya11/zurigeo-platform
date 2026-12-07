package com.zurigeo.enforcement.detection;

import static com.zurigeo.enforcement.support.Fixtures.mining;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.zurigeo.events.DetectionEvent;

class DetectionValidationTest {

    @Test
    void acceptsAWellFormedEvent() {
        assertThatCode(() -> DetectionService.validate(mining("d1", 5.3, -2.0, 0.1, 0.9))).doesNotThrowAnyException();
    }

    @Test
    void rejectsMalformedEventsSoTheyAreDeadLetteredNotRetried() {
        DetectionEvent ok = mining("d1", 5.3, -2.0, 0.1, 0.9);
        assertThatThrownBy(() -> DetectionService.validate(null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DetectionService.validate(mining(" ", 5.3, -2.0, 0.1, 0.9)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DetectionService.validate(mining("d1", 95, -2.0, 0.1, 0.9)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DetectionService.validate(mining("d1", 5.3, -2.0, 0.1, 1.5)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DetectionService.validate(new DetectionEvent(ok.detectionId(), ok.sweepId(), "FORESTRY",
                ok.detectedAt(), ok.imageryStart(), ok.imageryEnd(), ok.lat(), ok.lon(), ok.areaKm2(), null, null,
                ok.kind(), ok.confidence(), null))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DetectionService.validate(new DetectionEvent(ok.detectionId(), ok.sweepId(), ok.domain(),
                ok.detectedAt(), ok.imageryEnd(), ok.imageryStart(), ok.lat(), ok.lon(), ok.areaKm2(), null, null,
                ok.kind(), ok.confidence(), null))).isInstanceOf(IllegalArgumentException.class);
    }
}
