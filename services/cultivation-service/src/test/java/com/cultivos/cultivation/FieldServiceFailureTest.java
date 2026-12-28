package com.cultivos.cultivation;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@DisplayName("If field-service is down, the response is 503 and nothing is saved")
class FieldServiceFailureTest extends ApiTest {

    private final UUID id = UUID.randomUUID();
    private final UUID field = newField(1000);

    @Test
    void stopped() throws Exception {
        FieldServiceStub.stop();
        try {
            refuses();
            // The contract does not list 503 for crop history yet, so these are not checked against it.
            unchecked(get("/api/v1/crop-history/" + field)).andExpect(status().isServiceUnavailable());
            unchecked(put("/api/v1/crop-history/" + field).contentType(MediaType.APPLICATION_JSON).content("[]"))
                    .andExpect(status().isServiceUnavailable());
        } finally {
            FieldServiceStub.startAgain();
        }
        save(farmer, id, plan(field, "MAIZE", 100)).andExpect(status().isCreated());
    }

    @Test
    void triesOnceMoreAfterA503() throws Exception {
        FieldServiceStub.FAILURES.set(2);
        refuses();
        assertThat(FieldServiceStub.REQUESTS).hasValue(2);

        FieldServiceStub.FAILURES.set(1);
        save(farmer, id, plan(field, "MAIZE", 100)).andExpect(status().isCreated());
        assertThat(FieldServiceStub.REQUESTS).hasValue(4);
    }

    @ParameterizedTest
    @ValueSource(ints = {500, 401, 403, 429})
    void anyOtherErrorIsNotRepeated(int status) throws Exception {
        FieldServiceStub.failStatus = status;
        FieldServiceStub.FAILURES.set(1);
        refuses();
        assertThat(FieldServiceStub.REQUESTS).hasValue(1);
    }

    @Test
    void aSlowAnswerStopsAfterThreeSeconds() throws Exception {
        FieldServiceStub.delayMillis = 5_000;
        Instant start = Instant.now();
        refuses();
        assertThat(Duration.between(start, Instant.now())).isBetween(Duration.ofMillis(2_900), Duration.ofSeconds(4));
        assertThat(FieldServiceStub.REQUESTS).hasValue(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "null", "{}", "not json", "[]"})
    void anUnreadableAnswer(String answer) throws Exception {
        FieldServiceStub.brokenAnswer = answer;
        refuses();
    }

    @Test
    void isNotNeededOnceTheFieldIsKnown() throws Exception {
        save(farmer, id, plan(field, "MAIZE", 100)).andExpect(status().isCreated());
        FieldServiceStub.FAILURES.set(100);
        save(farmer, id, plan(field, "MAIZE", 200).put("version", 0)).andExpect(status().isOk());
        read(farmer, "/api/v1/crop-history/" + field).andExpect(status().isOk());
        withdraw(farmer, id).andExpect(status().isNoContent());
    }

    private void refuses() throws Exception {
        ObjectNode plan = plan(field, "MAIZE", 100);
        save(farmer, id, plan).andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.status").value(503));
        assertThat(plans(farmer)).isEmpty();
        assertThat(jdbc.sql("SELECT count(*) FROM cultivation.field_copy WHERE field_id = ?").param(field)
                .query(Long.class).single()).isZero();
    }

    private ResultActions unchecked(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request.header("Authorization", "Bearer " + TestIssuer.farmer(farmer)));
    }
}
