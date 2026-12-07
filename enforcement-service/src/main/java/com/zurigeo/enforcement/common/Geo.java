package com.zurigeo.enforcement.common;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LinearRing;
import org.locationtech.jts.geom.MultiPolygon;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.Polygon;
import org.locationtech.jts.geom.PrecisionModel;

/** WGS84 geometry helpers and a minimal GeoJSON (Polygon / MultiPolygon) codec. */
public final class Geo {

    public static final int WGS84 = 4326;
    private static final GeometryFactory FACTORY = new GeometryFactory(new PrecisionModel(), WGS84);

    private Geo() {}

    public static Point point(double lat, double lon) {
        requireLatLon(lat, lon);
        return FACTORY.createPoint(new Coordinate(lon, lat));   // GeoJSON / JTS order is (x=lon, y=lat)
    }

    public static void requireLatLon(double lat, double lon) {
        if (!(lat >= -90 && lat <= 90) || !(lon >= -180 && lon <= 180)) {
            throw new IllegalArgumentException("Coordinates out of range: lat=" + lat + ", lon=" + lon);
        }
    }

    /** Parses a GeoJSON Polygon or MultiPolygon geometry object into a valid MultiPolygon. */
    public static MultiPolygon multiPolygonFromGeoJson(Map<String, Object> geometry) {
        if (geometry == null) {
            throw new IllegalArgumentException("geometry is required");
        }
        Object type = geometry.get("type");
        Object coords = geometry.get("coordinates");
        MultiPolygon result = switch (String.valueOf(type)) {
            case "Polygon" -> FACTORY.createMultiPolygon(new Polygon[] {polygon(asList(coords))});
            case "MultiPolygon" -> FACTORY.createMultiPolygon(
                    asList(coords).stream().map(p -> polygon(asList(p))).toArray(Polygon[]::new));
            default -> throw new IllegalArgumentException("geometry.type must be Polygon or MultiPolygon, got " + type);
        };
        if (!result.isValid()) {
            throw new IllegalArgumentException("geometry is not a valid polygon (self-intersecting or unclosed?)");
        }
        return result;
    }

    public static Map<String, Object> toGeoJson(MultiPolygon mp) {
        List<Object> polys = new ArrayList<>();
        for (int i = 0; i < mp.getNumGeometries(); i++) {
            Polygon p = (Polygon) mp.getGeometryN(i);
            List<Object> rings = new ArrayList<>();
            rings.add(ring(p.getExteriorRing()));
            for (int h = 0; h < p.getNumInteriorRing(); h++) {
                rings.add(ring(p.getInteriorRingN(h)));
            }
            polys.add(rings);
        }
        return Map.of("type", "MultiPolygon", "coordinates", polys);
    }

    private static List<List<Double>> ring(LinearRing r) {
        List<List<Double>> out = new ArrayList<>();
        for (Coordinate c : r.getCoordinates()) {
            out.add(List.of(c.x, c.y));
        }
        return out;
    }

    private static Polygon polygon(List<?> rings) {
        if (rings.isEmpty()) {
            throw new IllegalArgumentException("polygon has no rings");
        }
        LinearRing shell = linearRing(asList(rings.get(0)));
        LinearRing[] holes = rings.stream().skip(1).map(r -> linearRing(asList(r))).toArray(LinearRing[]::new);
        return FACTORY.createPolygon(shell, holes);
    }

    private static LinearRing linearRing(List<?> positions) {
        Coordinate[] cs = positions.stream().map(pos -> {
            List<?> xy = asList(pos);
            if (xy.size() < 2) {
                throw new IllegalArgumentException("position needs [lon, lat]");
            }
            double lon = ((Number) xy.get(0)).doubleValue();
            double lat = ((Number) xy.get(1)).doubleValue();
            requireLatLon(lat, lon);
            return new Coordinate(lon, lat);
        }).toArray(Coordinate[]::new);
        if (cs.length < 4 || !cs[0].equals2D(cs[cs.length - 1])) {
            throw new IllegalArgumentException("ring must be closed and have at least 4 positions");
        }
        return FACTORY.createLinearRing(cs);
    }

    private static List<?> asList(Object o) {
        if (o instanceof List<?> l) {
            return l;
        }
        throw new IllegalArgumentException("malformed GeoJSON coordinates");
    }
}
