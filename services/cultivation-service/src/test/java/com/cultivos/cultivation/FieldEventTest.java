package com.cultivos.cultivation;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FieldEventTest extends ApiTest {

    private final UUID maize = UUID.randomUUID();
    private final UUID cowpea = UUID.randomUUID();
    private final UUID sesame = UUID.randomUUID();

    @Test
    @DisplayName("S1-21: a smaller field marks the plans that no longer fit, until they are corrected")
    void aSmallerFieldAsksForCorrection() throws Exception {
        UUID field = newField(1000);
        save(farmer, maize, plan(field, "MAIZE", 400)).andExpect(status().isCreated());
        save(farmer, cowpea, plan(field, "COWPEA", 400)).andExpect(status().isCreated());
        save(farmer, sesame, plan(field, "SESAME", 200)).andExpect(status().isCreated());
        UUID fits = UUID.randomUUID();
        save(farmer, fits, plan(field, "MAIZE", 300).put("seasonYear", YEAR - 1)).andExpect(status().isCreated());

        waitUntilConsumed(sendChanged(field, farmer, 300, 1));

        assertThat(plans(farmer).findValuesAsText("needsReview")).containsExactly("true", "true", "true");
        assertThat(plan(farmer, maize).get("version").asInt()).isZero();
        read(farmer, "/api/v1/planting-plans?season=MAHA&seasonYear=" + (YEAR - 1))
                .andExpect(jsonPath("$[0].needsReview").value(false));

        // No single change is enough here, so each smaller area is accepted on the way.
        save(farmer, maize, plan(field, "MAIZE", 100).put("version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.needsReview").value(true));
        save(farmer, maize, plan(field, "MAIZE", 150).put("version", 1)).andExpect(status().isBadRequest());
        save(farmer, cowpea, plan(field, "COWPEA", 100).put("version", 0)).andExpect(status().isOk());
        assertThat(plan(farmer, sesame).get("needsReview").asBoolean()).isTrue();
        save(farmer, sesame, plan(field, "SESAME", 100).put("version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.needsReview").value(false));
        assertThat(plans(farmer).findValuesAsText("needsReview")).containsExactly("false", "false", "false");
    }

    @Test
    void withdrawingAPlanOrALargerFieldAlsoClearsTheMark() throws Exception {
        UUID field = newField(1000);
        save(farmer, maize, plan(field, "MAIZE", 600)).andExpect(status().isCreated());
        save(farmer, cowpea, plan(field, "COWPEA", 400)).andExpect(status().isCreated());
        waitUntilConsumed(sendChanged(field, farmer, 700, 1));
        assertThat(plan(farmer, maize).get("needsReview").asBoolean()).isTrue();

        withdraw(farmer, cowpea).andExpect(status().isNoContent());
        assertThat(plan(farmer, maize).get("needsReview").asBoolean()).isFalse();

        waitUntilConsumed(sendChanged(field, farmer, 500, 2));
        assertThat(plan(farmer, maize).get("needsReview").asBoolean()).isTrue();
        waitUntilConsumed(sendChanged(field, farmer, 650, 3));
        assertThat(plan(farmer, maize).get("needsReview").asBoolean()).isFalse();
    }

    @Test
    void repeatedAndOlderEventsAreIgnored() throws Exception {
        UUID field = newField(1000);
        save(farmer, maize, plan(field, "MAIZE", 1000)).andExpect(status().isCreated());
        waitUntilConsumed(sendChanged(field, farmer, 2000, 5));
        waitUntilConsumed(sendChanged(field, farmer, 10, 4)); // older
        assertThat(area(field)).isEqualTo(2000);

        UUID event = sendChanged(field, farmer, 3000, 6);
        waitUntilConsumed(event);
        sendChanged(event, field, farmer, 10, 7); // the same event ID again
        waitUntilConsumed(sendChanged(field, farmer, 10, 1)); // sent after it, so both were handled
        assertThat(area(field)).isEqualTo(3000);
    }

    @Test
    @DisplayName("Deleting a field removes its plans and history, and a late change does not bring it back")
    void aDeletedFieldStaysDeleted() throws Exception {
        UUID field = newField(1000);
        save(farmer, maize, plan(field, "MAIZE", 1000)).andExpect(status().isCreated());
        saveHistory(farmer, field, "[{\"season\":\"MAHA\",\"seasonYear\":2025,\"crops\":[\"SESAME\"]}]").andExpect(status().isOk());

        waitUntilConsumed(sendDeleted(field, 2));
        waitUntilConsumed(sendChanged(field, farmer, 1000, 1));

        assertThat(plans(farmer)).isEmpty();
        for (String table : List.of("field_copy", "crop_history", "planting_plan")) {
            assertThat(jdbc.sql("SELECT count(*) FROM cultivation." + table + " WHERE field_id = ?").param(field)
                    .query(Long.class).single()).as(table).isZero();
        }
        // field-service still answers here, as if it had replied just before the deletion.
        read(farmer, "/api/v1/crop-history/" + field).andExpect(status().isNotFound());
        save(farmer, maize, plan(field, "MAIZE", 100)).andExpect(status().isNotFound());
    }

    @Test
    void aPlanForAFieldThatJustGrewDoesNotWaitForTheEvent() throws Exception {
        UUID field = newField(1000);
        save(farmer, maize, plan(field, "MAIZE", 1000)).andExpect(status().isCreated());
        FieldServiceStub.FIELDS.put(field, new FieldServiceStub.StubField(farmer, 1500, 1));

        save(farmer, cowpea, plan(field, "COWPEA", 501)).andExpect(status().isBadRequest());
        save(farmer, cowpea, plan(field, "COWPEA", 500)).andExpect(status().isCreated());
    }

    @Test
    void anUnreadableEventGoesToTheDeadLettersAndDoesNotBlockOthers() throws Exception {
        String key = UUID.randomUUID().toString();
        kafka.send("field.changed", key, "{\"eventId\":\"" + UUID.randomUUID() + "\"}").get();
        kafka.send("field.changed", key, "not json").get();
        UUID field = UUID.randomUUID();
        waitUntilConsumed(sendChanged(field, farmer, 1000, 0));
        assertThat(area(field)).isEqualTo(1000);

        List<String> dead = new ArrayList<>();
        Map<String, Object> settings = Map.of("bootstrap.servers", KAFKA.getBootstrapServers(),
                "group.id", UUID.randomUUID().toString(), "auto.offset.reset", "earliest", "metadata.max.age.ms", 500);
        try (var consumer = new KafkaConsumer<>(settings, new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of("field.changed.dlt"));
            waitUntil(() -> {
                for (ConsumerRecord<String, String> event : consumer.poll(Duration.ofMillis(200))) {
                    if (key.equals(event.key())) {
                        dead.add(event.value());
                    }
                }
                return dead.size() == 2;
            });
        }
        assertThat(dead.get(1)).isEqualTo("not json");
    }

    private double area(UUID field) {
        return jdbc.sql("SELECT area_square_metres FROM cultivation.field_copy WHERE field_id = ?").param(field)
                .query(Double.class).single();
    }
}
