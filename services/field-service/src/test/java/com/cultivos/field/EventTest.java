package com.cultivos.field;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;
import org.testcontainers.DockerClientFactory;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class EventTest extends ApiTest {

    @Autowired
    DataSource database;
    @Autowired
    ApplicationContext context;

    @Test
    void tellsOtherServicesAboutANewAndADeletedField() throws Exception {
        ObjectNode field = newField().put("name", "Private name");
        JsonNode saved = body(create(farmer, field));
        String id = field.get("id").asText();
        create(farmer, field).andExpect(status().isOk()); // A repeated request sends nothing.
        remove(farmer, id).andExpect(status().isNoContent());

        List<ConsumerRecord<String, String>> events = receive(id, 2);

        ConsumerRecord<String, String> changed = events.stream().filter(e -> e.topic().equals("field.changed")).findFirst().orElseThrow();
        ConsumerRecord<String, String> deleted = events.stream().filter(e -> e.topic().equals("field.deleted")).findFirst().orElseThrow();
        JsonNode change = json.readTree(changed.value());
        assertThat(names(change)).containsExactlyInAnyOrder("eventId", "fieldId", "ownerId", "areaSquareMetres",
                "districtId", "agrarianAreaId", "waterAreaId", "version", "occurredAt");
        assertThat(change.get("fieldId").asText()).isEqualTo(id);
        assertThat(change.get("ownerId").asText()).isEqualTo(farmer.toString());
        assertThat(change.get("areaSquareMetres")).isEqualTo(saved.get("areaSquareMetres"));
        assertThat(change.get("version").asInt()).isZero();
        assertThat(change.get("occurredAt")).isEqualTo(saved.get("updatedAt"));
        JsonNode deletion = json.readTree(deleted.value());
        assertThat(names(deletion)).containsExactlyInAnyOrder("eventId", "fieldId", "version", "occurredAt");
        assertThat(deletion.get("version").asInt()).isEqualTo(1);
        assertThat(Instant.parse(deletion.get("occurredAt").asText())).isAfter(Instant.parse(change.get("occurredAt").asText()));
    }

    @Test
    void onlyANewBoundaryOrAreaIsAnEvent() throws Exception {
        ObjectNode field = newField();
        create(farmer, field);
        String id = field.get("id").asText();

        update(farmer, id, field.put("version", 0).put("name", "Renamed")).andExpect(status().isOk());
        addSoil(farmer, id, "{\"testedOn\":\"2026-03-01\",\"source\":\"FIELD_KIT\",\"ph\":6}").andExpect(status().isCreated());
        assertThat(eventsSaved(id)).isEqualTo(1);

        field.remove("waterAreaId");
        update(farmer, id, field.put("version", 1)).andExpect(status().isOk());
        assertThat(eventsSaved(id)).isEqualTo(2);
        update(farmer, id, resize(field, 5).put("version", 2)).andExpect(status().isOk());
        assertThat(eventsSaved(id)).isEqualTo(3);
        update(farmer, id, field).andExpect(status().isOk()); // repeated
        update(farmer, id, resize(field, 6)).andExpect(status().isConflict());
        assertThat(eventsSaved(id)).isEqualTo(3);
    }

    @Test
    @DisplayName("A change and its event are saved together or not at all")
    void nothingIsSavedWithoutItsEvent() throws Exception {
        ObjectNode field = newField();
        create(farmer, field).andExpect(status().isCreated());
        String id = field.get("id").asText();
        ObjectNode other = newField();
        jdbc.sql("ALTER TABLE registry.outbox ADD CONSTRAINT broken CHECK (topic = '') NOT VALID").update();
        try {
            mvc.perform(delete("/api/v1/fields/" + id).header("Authorization", "Bearer " + TestIssuer.farmer(farmer)))
                    .andExpect(status().is5xxServerError());
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/fields")
                            .header("Authorization", "Bearer " + TestIssuer.farmer(farmer))
                            .contentType("application/json").content(json.writeValueAsBytes(other)))
                    .andExpect(status().is5xxServerError());
        } finally {
            jdbc.sql("ALTER TABLE registry.outbox DROP CONSTRAINT broken").update();
        }
        read(farmer, "/api/v1/fields/" + id).andExpect(status().isOk());
        read(farmer, "/api/v1/fields/" + other.get("id").asText()).andExpect(status().isNotFound());
        assertThat(eventsSaved(id)).isEqualTo(1);
    }

    @Test
    void ofManySimultaneousChangesOneWins() throws Exception {
        ObjectNode field = newField();
        create(farmer, field);
        String id = field.get("id").asText();
        List<Callable<Integer>> changes = new ArrayList<>();
        for (int i = 1; i <= 8; i++) {
            ObjectNode change = resize(field.deepCopy(), i).put("version", 0);
            changes.add(() -> update(farmer, id, change).andReturn().getResponse().getStatus());
        }
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> change : pool.invokeAll(changes)) {
                statuses.add(change.get());
            }
            assertThat(statuses).containsOnly(200, 409).containsOnlyOnce(200);
        }
        assertThat(eventsSaved(id)).isEqualTo(2);
    }

    @Test
    @DisplayName("Events wait while Kafka is down and arrive in order afterwards")
    void survivesAKafkaOutage() throws Exception {
        ObjectNode field = newField();
        String id = field.get("id").asText();
        var docker = DockerClientFactory.instance().client();
        docker.pauseContainerCmd(KAFKA.getContainerId()).exec();
        try {
            create(farmer, field).andExpect(status().isCreated());
            for (int version = 0; version < 5; version++) {
                update(farmer, id, resize(field, version + 1).put("version", version)).andExpect(status().isOk());
            }
            Thread.sleep(7_000); // Longer than one failed attempt.
            assertThat(unsent(id)).isEqualTo(6);
        } finally {
            docker.unpauseContainerCmd(KAFKA.getContainerId()).exec();
        }
        remove(farmer, id).andExpect(status().isNoContent());

        List<ConsumerRecord<String, String>> events = receive(id, 7);

        assertThat(versions(events, "field.changed")).containsExactly(0, 1, 2, 3, 4, 5);
        assertThat(versions(events, "field.deleted")).containsExactly(6);
    }

    @Test
    void onlyOneInstanceSendsAtATime() throws Exception {
        ObjectNode field = newField();
        String id = field.get("id").asText();
        try (Connection otherInstance = database.getConnection(); var lock = otherInstance.createStatement()) {
            lock.execute("SELECT pg_advisory_lock(hashtext('registry.outbox'))");
            create(farmer, field).andExpect(status().isCreated());
            Thread.sleep(2_500);
            assertThat(unsent(id)).isEqualTo(1);
            lock.execute("SELECT pg_advisory_unlock(hashtext('registry.outbox'))");
        }
        assertThat(receive(id, 1)).hasSize(1);
    }

    @Test
    void keepsSentEventsForSevenDaysAndUnsentOnesForever() {
        String key = UUID.randomUUID().toString();
        for (String sent : List.of("now() - interval '8 days'", "now() - interval '6 days'")) {
            jdbc.sql("INSERT INTO registry.outbox (id, topic, message_key, payload, created_at, sent_at) "
                    + "VALUES (gen_random_uuid(), 'test', ?, '{}', now() - interval '9 days', " + sent + ")").param(key).update();
        }

        ReflectionTestUtils.invokeMethod(context.getBean("outboxPublisher"), "deleteOld");

        assertThat(eventsSaved(key)).isEqualTo(1);
    }

    private ObjectNode resize(ObjectNode field, int size) throws Exception {
        String east = "80.60" + size;
        field.set("boundary", json.readTree(ring("[80.600,7.900],[%1$s,7.900],[%1$s,7.901],[80.600,7.901],[80.600,7.900]"
                .formatted(east + "5"))));
        return field;
    }

    private long eventsSaved(String key) {
        return jdbc.sql("SELECT count(*) FROM registry.outbox WHERE message_key = ?").param(key).query(Long.class).single();
    }

    private long unsent(String key) {
        return jdbc.sql("SELECT count(*) FROM registry.outbox WHERE message_key = ? AND sent_at IS NULL")
                .param(key).query(Long.class).single();
    }

    /** Reads as another service would, skipping repeated events. Fails when too few arrive in 20 seconds. */
    private List<ConsumerRecord<String, String>> receive(String key, int expected) throws Exception {
        Map<String, Object> settings = Map.of("bootstrap.servers", KAFKA.getBootstrapServers(),
                "group.id", UUID.randomUUID().toString(), "auto.offset.reset", "earliest", "metadata.max.age.ms", 500);
        Map<String, ConsumerRecord<String, String>> events = new LinkedHashMap<>();
        try (var consumer = new KafkaConsumer<>(settings, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of("field.changed", "field.deleted"));
            Instant end = Instant.now().plusSeconds(20);
            while (events.size() < expected && Instant.now().isBefore(end)) {
                for (ConsumerRecord<String, String> event : consumer.poll(Duration.ofMillis(200))) {
                    if (event.key().equals(key)) {
                        events.putIfAbsent(json.readTree(event.value()).get("eventId").asText(), event);
                    }
                }
            }
        }
        assertThat(events).hasSize(expected);
        return List.copyOf(events.values());
    }

    private List<Integer> versions(List<ConsumerRecord<String, String>> events, String topic) throws Exception {
        List<Integer> versions = new ArrayList<>();
        for (ConsumerRecord<String, String> event : events) {
            if (event.topic().equals(topic)) {
                versions.add(json.readTree(event.value()).get("version").asInt());
            }
        }
        return versions;
    }

    private static List<String> names(JsonNode event) {
        List<String> names = new ArrayList<>();
        event.fieldNames().forEachRemaining(names::add);
        return names;
    }
}
