package com.cultivos.field.registry;

import com.cultivos.field.common.InvalidInputException;

import java.util.List;

/** A GeoJSON polygon. Positions are longitude, then latitude. */
public record Polygon(String type, List<List<List<Double>>> coordinates) {

    static final int MIN_CORNERS = 3;
    static final int MAX_CORNERS = 200;

    /** Checks the shape of the JSON. PostGIS checks the geometry itself. */
    void check() {
        require("Polygon".equals(type), "The boundary must be a GeoJSON Polygon");
        require(coordinates != null && coordinates.size() == 1 && coordinates.getFirst() != null,
                "The boundary must be one line without holes");
        List<List<Double>> ring = coordinates.getFirst();
        // The first position is repeated at the end to close the line.
        require(ring.size() > MIN_CORNERS && ring.size() <= MAX_CORNERS + 1,
                "The boundary must have " + MIN_CORNERS + " to " + MAX_CORNERS + " corners");
        require(ring.stream().allMatch(Polygon::isPosition), "Each corner must be a longitude and a latitude");
        require(ring.getFirst().equals(ring.getLast()), "The boundary must end where it starts");
    }

    private static boolean isPosition(List<Double> position) {
        return position != null && position.size() == 2
                && isWithin(position.get(0), 180) && isWithin(position.get(1), 90);
    }

    private static boolean isWithin(Double value, double limit) {
        return value != null && Math.abs(value) <= limit; // also false for NaN
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new InvalidInputException("boundary", message);
        }
    }
}
