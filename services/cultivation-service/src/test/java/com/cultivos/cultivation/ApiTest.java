package com.cultivos.cultivation;

import com.atlassian.oai.validator.OpenApiInteractionValidator;
import com.atlassian.oai.validator.mockmvc.MockMvcResponse;
import com.atlassian.oai.validator.model.Request;
import com.atlassian.oai.validator.report.LevelResolverFactory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.lifecycle.Startables;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** Runs the whole service against real PostgreSQL and Kafka. Responses are checked against the API contract. */
@SpringBootTest
@AutoConfigureMockMvc
abstract class ApiTest {

    static final UUID DISTRICT = UUID.fromString("a0000000-0000-4000-8000-000000000001");
    static final UUID AGRARIAN_AREA = UUID.fromString("a0000000-0000-4000-8000-000000000011");
    static final int YEAR = LocalDate.now(ZoneId.of("Asia/Colombo")).getYear();

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17.12");
    static final KafkaContainer KAFKA = new KafkaContainer("apache/kafka:4.3.1");

    private static final OpenApiInteractionValidator CONTRACT = OpenApiInteractionValidator
            .createForSpecificationUrl("contract/cultivation-service.yaml").withBasePathOverride("/api/v1")
            // The validator applies this rule to each part of an allOf separately, so it refuses every plan.
            .withLevelResolver(LevelResolverFactory.withAdditionalPropertiesIgnored()).build();

    static {
        Startables.deepStart(POSTGRES, KAFKA).join();
    }

    @DynamicPropertySource
    static void settings(DynamicPropertyRegistry registry) {
        registry.add("DB_URL", POSTGRES::getJdbcUrl);
        registry.add("DB_USERNAME", POSTGRES::getUsername);
        registry.add("DB_PASSWORD", POSTGRES::getPassword);
        registry.add("KAFKA_BOOTSTRAP", KAFKA::getBootstrapServers);
        registry.add("JWT_ISSUER", () -> TestIssuer.ISSUER);
        registry.add("JWT_KEYS_URL", TestIssuer::keysUrl);
        registry.add("totals.scheduled", () -> false); // Tests run the job themselves.
        registry.add("FIELD_SERVICE_URL", FieldServiceStub::url);
    }

    @Autowired
    MockMvc mvc;
    @Autowired
    ObjectMapper json;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    KafkaTemplate<String, String> kafka;

    final UUID farmer = UUID.randomUUID();

    @BeforeEach
    void resetFieldService() {
        FieldServiceStub.reset();
    }

    /** A field that only field-service knows about so far. */
    UUID newField(double area) {
        UUID id = UUID.randomUUID();
        FieldServiceStub.FIELDS.put(id, new FieldServiceStub.StubField(farmer, area, 0));
        return id;
    }

    ObjectNode plan(UUID field, String crop, double area) {
        return json.createObjectNode().put("fieldId", field.toString()).put("season", "MAHA").put("seasonYear", YEAR)
                .put("crop", crop).put("areaSquareMetres", area);
    }

    ResultActions save(UUID user, UUID id, JsonNode plan) throws Exception {
        return send(user, put("/api/v1/planting-plans/{id}", id), plan);
    }

    ResultActions withdraw(UUID user, UUID id) throws Exception {
        return call(TestIssuer.farmer(user), delete("/api/v1/planting-plans/{id}", id));
    }

    JsonNode plans(UUID user) throws Exception {
        return body(read(user, "/api/v1/planting-plans?season=MAHA&seasonYear=" + YEAR));
    }

    JsonNode plan(UUID user, UUID id) throws Exception {
        for (JsonNode plan : plans(user)) {
            if (plan.get("id").asText().equals(id.toString())) {
                return plan;
            }
        }
        return null;
    }

    ResultActions saveHistory(UUID user, UUID field, String seasons) throws Exception {
        return send(user, put("/api/v1/crop-history/{id}", field), json.readTree(seasons));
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
                    Request.Method.valueOf(result.getRequest().getMethod()), MockMvcResponse.of(result.getResponse()));
            if (report.hasErrors()) {
                throw new AssertionError("Response breaks the contract: " + report);
            }
        });
    }

    JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsByteArray());
    }

    UUID sendChanged(UUID field, UUID owner, double area, int version) throws Exception {
        UUID eventId = UUID.randomUUID();
        sendChanged(eventId, field, owner, area, version);
        return eventId;
    }

    void sendChanged(UUID eventId, UUID field, UUID owner, double area, int version) throws Exception {
        kafka.send("field.changed", field.toString(), """
                {"eventId":"%s","fieldId":"%s","ownerId":"%s","areaSquareMetres":%s,"districtId":"%s",
                 "agrarianAreaId":"%s","version":%d,"occurredAt":"2026-01-01T00:00:00Z"}"""
                .formatted(eventId, field, owner, area, DISTRICT, AGRARIAN_AREA, version)).get();
    }

    UUID sendDeleted(UUID field, int version) throws Exception {
        UUID eventId = UUID.randomUUID();
        kafka.send("field.deleted", field.toString(), """
                {"eventId":"%s","fieldId":"%s","version":%d,"occurredAt":"2026-01-01T00:00:00Z"}"""
                .formatted(eventId, field, version)).get();
        return eventId;
    }

    void waitUntilConsumed(UUID eventId) throws Exception {
        waitUntil(() -> jdbc.sql("SELECT EXISTS (SELECT 1 FROM cultivation.consumed_event WHERE event_id = ?)")
                .param(eventId).query(Boolean.class).single());
    }

    static void waitUntil(Callable<Boolean> condition) throws Exception {
        long end = System.nanoTime() + 20_000_000_000L;
        while (!condition.call()) {
            assertThat(System.nanoTime()).as("Waited 20 seconds").isLessThan(end);
            Thread.sleep(50);
        }
    }

    private ResultActions send(UUID user, MockHttpServletRequestBuilder request, JsonNode content) throws Exception {
        return call(TestIssuer.farmer(user),
                request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(content)));
    }
}
