package com.zurigeo.vessel.correlation;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Grid cells for the spatial join. Kafka Streams joins by key, so "near each other" has to become
 * "same key": detections go to their own cell, and an AIS report also goes to any neighbouring
 * cell it is within {@code marginMeters} of, so a match across a cell border is never missed.
 */
public final class GeoCells {

    private static final double METERS_PER_DEGREE_LAT = 111_320.0;
    private static final double EARTH_RADIUS_M = 6_371_000.0;

    private final double cellDegrees;

    public GeoCells(double cellDegrees) {
        this.cellDegrees = cellDegrees;
    }

    public String cellOf(double lat, double lon) {
        return key(row(lat), col(lon));
    }

    /** The point's own cell first, then each neighbour within the margin (1 to 4 cells in total). */
    public List<String> cellsWithin(double lat, double lon, double marginMeters) {
        long r = row(lat);
        long c = col(lon);
        double marginLat = marginMeters / METERS_PER_DEGREE_LAT;
        double marginLon = marginMeters / (METERS_PER_DEGREE_LAT * Math.max(0.01, Math.cos(Math.toRadians(lat))));
        List<Long> rows = neighbours(r, lat, marginLat);
        List<Long> cols = neighbours(c, lon, marginLon);
        List<String> cells = new ArrayList<>();
        for (long rr : rows) {
            for (long cc : cols) {
                cells.add(key(rr, cc));
            }
        }
        return cells;
    }

    private List<Long> neighbours(long index, double value, double margin) {
        List<Long> out = new ArrayList<>(List.of(index));
        double start = index * cellDegrees;
        if (value - start < margin) {
            out.add(index - 1);
        }
        if (start + cellDegrees - value < margin) {
            out.add(index + 1);
        }
        return out;
    }

    private long row(double lat) {
        return (long) Math.floor(lat / cellDegrees);
    }

    private long col(double lon) {
        return (long) Math.floor(lon / cellDegrees);
    }

    private static String key(long row, long col) {
        return String.format(Locale.ROOT, "%d:%d", row, col);
    }

    /** Initial great-circle bearing from point 1 to point 2, degrees clockwise from north in [0, 360). */
    public static double bearingDegrees(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1);
        double p2 = Math.toRadians(lat2);
        double dLon = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dLon) * Math.cos(p2);
        double x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dLon);
        return (Math.toDegrees(Math.atan2(y, x)) + 360) % 360;
    }

    /** Smallest angle between two headings, in [0, 180]. */
    public static double headingChange(double from, double to) {
        double d = Math.abs(to - from) % 360;
        return d > 180 ? 360 - d : d;
    }

    /** Great-circle distance in metres. */
    public static double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * EARTH_RADIUS_M * Math.asin(Math.min(1, Math.sqrt(a)));
    }
}
