package com.cultivos.field;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.mockmvc.MockMvcResponse;
import com.atlassian.oai.validator.model.Request;
import com.atlassian.oai.validator.report.LevelResolverFactory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.utility.DockerImageName;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Runs the whole service against real PostGIS. Every response is checked against the API contract. */
@SpringBootTest
@AutoConfigureMockMvc
abstract class ApiTest {

    static final String DISTRICT_A = area(1);
    static final String DISTRICT_B = area(2);
    static final String AGRARIAN_A = area(11);
    static final String AGRARIAN_C = area(13);
    static final String TANK_A = area(21);

    /** About 1.2 hectares of invented land. */
    static final String SQUARE = ring("[80.600,7.900],[80.601,7.900],[80.601,7.901],[80.600,7.901],[80.600,7.900]");

    private static final PostgreSQLContainer<?> POSTGIS = new PostgreSQLContainer<>(
            DockerImageName.parse("postgis/postgis:17-3.5").asCompatibleSubstituteFor("postgres"));

    private static final OpenApiInteractionValidator CONTRACT = OpenApiInteractionValidator
            .createForSpecificationUrl("contract/field-service.yaml").withBasePathOverride("/api/v1")
            // The validator applies this rule to each part of an allOf separately, so it refuses every field.
            .withLevelResolver(LevelResolverFactory.withAdditionalPropertiesIgnored()).build();

    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.3.1");

    static {
        Startables.deepStart(POSTGIS, KAFKA).join();
    }

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("DB_URL", POSTGIS::getJdbcUrl);
        registry.add("DB_USERNAME", POSTGIS::getUsername);
        registry.add("DB_PASSWORD", POSTGIS::getPassword);
        registry.add("KAFKA_BOOTSTRAP", KAFKA::getBootstrapServers);
        registry.add("JWT_ISSUER", () -> TestIssuer.ISSUER);
        registry.add("JWT_KEYS_URL", TestIssuer::keysUrl);
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;
    @Autowired
    JdbcClient jdbc;

    final UUID farmer = UUID.randomUUID();

    ObjectNode newField() throws Exception {
        ObjectNode field = (ObjectNode) json.readTree("""
                {"name": "Tank field", "climaticZone": "DRY", "landType": "HIGHLAND", "waterSource": "TANK_OR_ANICUT",
                 "districtId": "%s", "agrarianAreaId": "%s", "waterAreaId": "%s"}
                """.formatted(DISTRICT_A, AGRARIAN_A, TANK_A));
        field.put("id", UUID.randomUUID().toString());
        field.set("boundary", json.readTree(SQUARE));
        return field;
    }

    ResultActions create(UUID user, JsonNode field) throws Exception {
        return send(user, post("/api/v1/fields"), field);
    }

    ResultActions update(UUID user, String id, JsonNode field) throws Exception {
        return send(user, put("/api/v1/fields/{id}", id), field);
    }

    ResultActions remove(UUID user, String id) throws Exception {
        return call(TestIssuer.farmer(user), delete("/api/v1/fields/{id}", id));
    }

    ResultActions addSoil(UUID user, String fieldId, String soil) throws Exception {
        return send(user, post("/api/v1/fields/{id}/soil-records", fieldId), json.readTree(soil));
    }

    ResultActions read(UUID user, String path) throws Exception {
        return call(TestIssuer.farmer(user), get(path));
    }

    ResultActions call(String token, MockHttpServletRequestBuilder request) throws Exception {
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return mvc.perform(request).andExpect(result -> {
            var report = CONTRACT.validateResponse(result.getRequest().getRequestURI(),
                    Request.Method.valueOf(result.getRequest().getMethod()),
                    MockMvcResponse.of(result.getResponse()));
            if (report.hasErrors()) {
                throw new AssertionError("Response breaks the contract: " + report);
            }
        });
    }

    JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }

    static String ring(String positions) {
        return "{\"type\":\"Polygon\",\"coordinates\":[[" + positions + "]]}";
    }

    private ResultActions send(UUID user, MockHttpServletRequestBuilder request, JsonNode field) throws Exception {
        return call(TestIssuer.farmer(user),
                request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(field)));
    }

    private static String area(int number) {
        return "a0000000-0000-4000-8000-%012d".formatted(number);
    }
}
