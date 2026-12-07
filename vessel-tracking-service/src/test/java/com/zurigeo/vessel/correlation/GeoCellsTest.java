package com.zurigeo.vessel.correlation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

class GeoCellsTest {

    private final GeoCells cells = new GeoCells(0.1);

    @Test
    void interiorPointsStayInTheirOwnCell() {
        assertThat(cells.cellsWithin(5.05, -0.85, 1000)).containsExactly(cells.cellOf(5.05, -0.85));
    }

    @Test
    void pointsNearABorderAlsoGoToTheNeighbour() {
        assertThat(cells.cellsWithin(5.0995, -0.85, 1000)).hasSize(2)
                .contains(cells.cellOf(5.0995, -0.85), cells.cellOf(5.1005, -0.85));
    }

    @Test
    void pointsNearACornerGoToFourCells() {
        assertThat(cells.cellsWithin(5.0995, -0.8005, 1000)).hasSize(4);
    }

    @Test
    void cellsAreStableAcrossTheMeridian() {
        assertThat(cells.cellOf(5.0, -0.001)).isNotEqualTo(cells.cellOf(5.0, 0.001));
    }

    @Test
    void distanceIsGreatCircle() {
        // 0.1° of latitude is ~11.1 km anywhere.
        assertThat(GeoCells.distanceMeters(5.0, -0.8, 5.1, -0.8)).isCloseTo(11_119, within(10.0));
    }

    @org.junit.jupiter.api.Test
    void bearingsAndHeadingChanges() {
        assertThat(GeoCells.bearingDegrees(5.0, -1.0, 5.1, -1.0)).isCloseTo(0.0, org.assertj.core.data.Offset.offset(0.1));
        assertThat(GeoCells.bearingDegrees(5.0, -1.0, 5.0, -0.9)).isCloseTo(90.0, org.assertj.core.data.Offset.offset(0.1));
        assertThat(GeoCells.headingChange(350, 10)).isEqualTo(20);
        assertThat(GeoCells.headingChange(90, 270)).isEqualTo(180);
    }
}
