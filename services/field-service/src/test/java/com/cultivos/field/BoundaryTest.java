package com.cultivos.field;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.data.Percentage.withPercentage;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class BoundaryTest extends ApiTest {

    /** WGS 84 ellipsoid. */
    private static final double RADIUS = 6_378_137;
    private static final double E2 = 0.00669437999014;

    @ParameterizedTest(name = "{2} m by {3} m at {0}, {1}")
    @CsvSource({"80.60, 7.90, 100, 100", "80.60, 7.90, 6, 5", "80.77, 6.95, 40, 250", "80.10, 9.60, 990, 1000"})
    @DisplayName("S1-4: the area is within 1% of a known field")
    void calculatesTheArea(double longitude, double latitude, double width, double height) throws Exception {
        ObjectNode field = newField();
        field.set("boundary", json.readTree(rectangle(longitude, latitude, width, height)));

        double area = body(create(farmer, field).andExpect(status().isCreated())).get("areaSquareMetres").asDouble();

        assertThat(area).isCloseTo(width * height, withPercentage(1));
    }

    @Test
    void theDirectionOfDrawingDoesNotMatter() throws Exception {
        ObjectNode field = newField();
        double area = body(create(farmer, field)).get("areaSquareMetres").asDouble();
        ObjectNode reversed = newField();
        reversed.set("boundary", json.readTree(
                ring("[80.600,7.900],[80.600,7.901],[80.601,7.901],[80.601,7.900],[80.600,7.900]")));

        assertThat(body(create(farmer, reversed)).get("areaSquareMetres").asDouble()).isCloseTo(area, withPercentage(0.001));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            crossing lines      | cross | [80.600,7.900],[80.601,7.901],[80.601,7.900],[80.600,7.901],[80.600,7.900]
            a line drawn back   | cross | [80.600,7.900],[80.601,7.900],[80.602,7.900],[80.600,7.900]
            one repeated corner | cross | [80.600,7.900],[80.600,7.900],[80.600,7.900],[80.600,7.900]
            """)
    @DisplayName("S1-5: a crossing boundary is refused")
    void refusesCrossingLines(String name, String message, String positions) throws Exception {
        refuses(ring(positions), message);
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({"Chennai, 80.27, 13.08", "Rameswaram, 79.31, 9.28", "sea off Colombo, 79.60, 6.93",
            "Male, 73.51, 4.17", "swapped values, 7.90, 80.60"})
    @DisplayName("S1-5: a boundary outside Sri Lanka is refused")
    void refusesOtherCountries(String place, double longitude, double latitude) throws Exception {
        refuses(rectangle(longitude, latitude, 100, 100), "inside Sri Lanka");
    }

    /** Towns near every coast, so the rough outline does not refuse real farm land. */
    @ParameterizedTest(name = "{0}")
    @CsvSource({"Point Pedro, 80.23, 9.82", "Delft, 79.69, 9.51", "Talaimannar, 79.73, 9.09", "Kalpitiya, 79.76, 8.23",
            "Negombo, 79.84, 7.21", "Colombo, 79.86, 6.93", "Galle, 80.22, 6.04", "Dondra, 80.59, 5.93",
            "Hambantota, 81.12, 6.13", "Kirinda, 81.34, 6.22", "Pottuvil, 81.83, 6.87", "Batticaloa, 81.69, 7.72",
            "Trincomalee, 81.23, 8.57", "Mullaitivu, 80.81, 9.27", "Nuwara Eliya, 80.77, 6.95"})
    void acceptsTheWholeCountry(String place, double longitude, double latitude) throws Exception {
        ObjectNode field = newField();
        field.set("boundary", json.readTree(rectangle(longitude, latitude, 100, 100)));

        create(farmer, field).andExpect(status().isCreated());
    }

    @Test
    void refusesFieldsThatAreTooSmallOrTooLarge() throws Exception {
        refuses(rectangle(80.6, 7.9, 4, 6), "smaller than 25");
        refuses(rectangle(80.6, 7.9, 1010, 1000), "larger than 100 hectares");
    }

    @Test
    void acceptsThreeToTwoHundredCorners() throws Exception {
        for (int corners : new int[]{3, 200}) {
            ObjectNode field = newField();
            field.set("boundary", json.readTree(circle(corners)));
            create(farmer, field).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.boundary.coordinates[0].length()").value(corners + 1));
        }
        refuses(circle(201), "3 to 200 corners");
    }

    @ParameterizedTest(name = "{1}")
    @CsvSource(delimiter = '|', quoteCharacter = '~', textBlock = """
            {"type":"Point","coordinates":[[[80.6,7.9]]]}                                                  | must be a GeoJSON Polygon
            {"type":"Polygon"}                                                                             | without holes
            {"type":"Polygon","coordinates":[]}                                                            | without holes
            {"type":"Polygon","coordinates":[null]}                                                        | without holes
            {"type":"Polygon","coordinates":[[[80.6,7.9],[80.7,7.9],[80.7,8],[80.6,7.9]],[[80.6,7.9]]]}    | without holes
            {"type":"Polygon","coordinates":[[[80.6,7.9],[80.601,7.9],[80.6,7.9]]]}                        | 3 to 200 corners
            {"type":"Polygon","coordinates":[[[80.6,7.9],[80.601,7.9],[80.601,7.901],[80.6,7.901]]]}       | end where it starts
            {"type":"Polygon","coordinates":[[[80.6,7.9],[80.601],[80.601,7.901],[80.6,7.9]]]}             | longitude and a latitude
            {"type":"Polygon","coordinates":[[[80.6,7.9],null,[80.601,7.901],[80.6,7.9]]]}                 | longitude and a latitude
            {"type":"Polygon","coordinates":[[[80.6,7.9],[80.6,"NaN"],[80.601,7.901],[80.6,7.9]]]}         | longitude and a latitude
            {"type":"Polygon","coordinates":[[[80.6,7.9],[1e300,7.9],[80.601,7.901],[80.6,7.9]]]}          | longitude and a latitude
            """)
    void refusesABrokenShape(String boundary, String message) throws Exception {
        refuses(boundary, message);
    }

    private void refuses(String boundary, String message) throws Exception {
        ObjectNode field = newField();
        field.set("boundary", json.readTree(boundary));
        create(farmer, field).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("boundary"))
                .andExpect(jsonPath("$.errors[0].message").value(containsString(message)));
    }

    /** A rectangle in metres, worked out from the ellipsoid and not from PostGIS. */
    private static String rectangle(double longitude, double latitude, double width, double height) {
        double sin = Math.sin(Math.toRadians(latitude));
        double curve = Math.sqrt(1 - E2 * sin * sin);
        double east = longitude + Math.toDegrees(width * curve / (RADIUS * Math.cos(Math.toRadians(latitude))));
        double north = latitude + Math.toDegrees(height * Math.pow(curve, 3) / (RADIUS * (1 - E2)));
        return ring(String.format(Locale.ROOT, "[%1$.9f,%2$.9f],[%3$.9f,%2$.9f],[%3$.9f,%4$.9f],[%1$.9f,%4$.9f],[%1$.9f,%2$.9f]",
                longitude, latitude, east, north));
    }

    private static String circle(int corners) {
        return ring(IntStream.rangeClosed(0, corners).mapToObj(i -> {
            double angle = 2 * Math.PI * (i % corners) / corners;
            return String.format(Locale.ROOT, "[%.9f,%.9f]", 80.6 + 0.001 * Math.cos(angle), 7.9 + 0.001 * Math.sin(angle));
        }).collect(Collectors.joining(",")));
    }
}
