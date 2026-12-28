package com.cultivos.cultivation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PlantingPlanApiTest extends ApiTest {

    private final UUID id = UUID.randomUUID();

    @Test
    void sharesListsChangesAndWithdrawsAPlan() throws Exception {
        UUID field = newField(12195.322334617376);
        ObjectNode sent = plan(field, "MAIZE", 12195.322334617376);

        JsonNode saved = body(save(farmer, id, sent).andExpect(status().isCreated()));
        sent.fields().forEachRemaining(input ->
                assertThat(saved.get(input.getKey())).as(input.getKey()).isEqualTo(input.getValue()));
        assertThat(saved.get("version").asInt()).isZero();
        assertThat(saved.get("needsReview").asBoolean()).isFalse();
        assertThat(saved.size()).isEqualTo(9); // Nothing else is returned, for example the owner.
        assertThat(plans(farmer)).containsExactly(saved);

        save(farmer, id, plan(field, "COWPEA", 500).put("version", 0)).andExpect(status().isOk())
                .andExpect(jsonPath("$.crop").value("COWPEA")).andExpect(jsonPath("$.version").value(1));

        withdraw(farmer, id).andExpect(status().isNoContent());
        assertThat(plans(farmer)).isEmpty();
        withdraw(farmer, id).andExpect(status().isNotFound());
        save(farmer, id, plan(field, "COWPEA", 400).put("version", 1)).andExpect(status().isNotFound());
        assertThat(FieldServiceStub.REQUESTS).as("the field is read only once").hasValue(1);
    }

    @Test
    void listsOnlyTheRequestedSeason() throws Exception {
        UUID field = newField(1000);
        save(farmer, id, plan(field, "MAIZE", 1000)).andExpect(status().isCreated());
        save(farmer, UUID.randomUUID(), plan(field, "MAIZE", 1000).put("season", "YALA")).andExpect(status().isCreated());
        save(farmer, UUID.randomUUID(), plan(field, "MAIZE", 1000).put("seasonYear", YEAR - 1)).andExpect(status().isCreated());

        assertThat(plans(farmer)).hasSize(1);
        read(farmer, "/api/v1/planting-plans?season=YALA&seasonYear=" + YEAR).andExpect(jsonPath("$", hasSize(1)));
        read(farmer, "/api/v1/planting-plans?season=YALA&seasonYear=1990").andExpect(jsonPath("$", hasSize(0)));
        for (String query : List.of("", "?season=MAHA", "?season=SPRING&seasonYear=2026", "?season=MAHA&seasonYear=x")) {
            read(farmer, "/api/v1/planting-plans" + query).andExpect(status().isBadRequest());
        }
    }

    @Test
    @DisplayName("S1-16: plans larger than the field are rejected")
    void refusesPlansLargerThanTheField() throws Exception {
        UUID field = newField(1000);
        save(farmer, id, plan(field, "MAIZE", 1000.02)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("areaSquareMetres"));
        save(farmer, id, plan(field, "MAIZE", 600)).andExpect(status().isCreated());
        UUID second = UUID.randomUUID();
        save(farmer, second, plan(field, "COWPEA", 401)).andExpect(status().isBadRequest());
        save(farmer, second, plan(field, "COWPEA", 400)).andExpect(status().isCreated());
        save(farmer, second, plan(field, "COWPEA", 401).put("version", 0)).andExpect(status().isBadRequest());
        save(farmer, id, plan(field, "MAIZE", 601).put("version", 0)).andExpect(status().isBadRequest());

        assertThat(plans(farmer).findValuesAsText("areaSquareMetres")).containsExactlyInAnyOrder("600.0", "400.0");
    }

    @Test
    @DisplayName("S1-16: plans saved at the same moment cannot exceed the field")
    void simultaneousPlansCannotExceedTheField() throws Exception {
        UUID field = newField(1000);
        List<Callable<Integer>> requests = new ArrayList<>();
        for (String crop : List.of("PADDY", "MAIZE", "GREEN_GRAM", "COWPEA", "GROUNDNUT", "CHILLI", "TOMATO", "SESAME")) {
            requests.add(() -> save(farmer, UUID.randomUUID(), plan(field, crop, 400)).andReturn().getResponse().getStatus());
        }
        List<Integer> statuses = together(requests);

        assertThat(statuses).containsOnly(201, 400);
        assertThat(Collections.frequency(statuses, 201)).isEqualTo(2);
        assertThat(plans(farmer)).hasSize(2);
    }

    @Test
    void repeatedRequestsAreSafe() throws Exception {
        UUID field = newField(1000);
        ObjectNode plan = plan(field, "MAIZE", 600);
        List<Integer> statuses = together(Collections.nCopies(8,
                () -> save(farmer, id, plan).andReturn().getResponse().getStatus()));
        assertThat(statuses).containsOnly(200, 201).containsOnlyOnce(201);

        ObjectNode change = plan(field, "MAIZE", 700).put("version", 0);
        save(farmer, id, change).andExpect(status().isOk());
        save(farmer, id, change).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        save(farmer, id, plan(field, "MAIZE", 800).put("version", 0)).andExpect(status().isConflict());
        save(farmer, id, plan(field, "MAIZE", 800)).andExpect(status().isConflict());
        assertThat(plan(farmer, id).get("areaSquareMetres").asInt()).isEqualTo(700);
    }

    @Test
    void aFieldHasOnePlanForACropAndSeason() throws Exception {
        UUID field = newField(1000);
        save(farmer, id, plan(field, "MAIZE", 100)).andExpect(status().isCreated());
        save(farmer, UUID.randomUUID(), plan(field, "MAIZE", 200)).andExpect(status().isConflict());
        UUID other = UUID.randomUUID();
        save(farmer, other, plan(field, "COWPEA", 200)).andExpect(status().isCreated());
        save(farmer, other, plan(field, "MAIZE", 200).put("version", 0)).andExpect(status().isConflict());
    }

    @Test
    void aPlanCannotMoveToAnotherField() throws Exception {
        save(farmer, id, plan(newField(1000), "MAIZE", 100)).andExpect(status().isCreated());
        save(farmer, id, plan(newField(1000), "MAIZE", 100).put("version", 0)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("fieldId"));
    }

    @Test
    @DisplayName("S1-7: another farmer's plans and fields return 404")
    void hidesOtherFarmersPlans() throws Exception {
        UUID stranger = UUID.randomUUID();
        UUID field = newField(1000);
        // Before and after this service has its own copy of the field.
        save(stranger, UUID.randomUUID(), plan(field, "MAIZE", 100)).andExpect(status().isNotFound());
        save(farmer, id, plan(field, "MAIZE", 100)).andExpect(status().isCreated());
        save(stranger, UUID.randomUUID(), plan(field, "COWPEA", 100)).andExpect(status().isNotFound());

        UUID ownField = UUID.randomUUID();
        FieldServiceStub.FIELDS.put(ownField, new FieldServiceStub.StubField(stranger, 1000, 0));
        save(stranger, id, plan(ownField, "MAIZE", 50)).andExpect(status().isNotFound());
        save(stranger, id, plan(field, "MAIZE", 50).put("version", 0)).andExpect(status().isNotFound());
        withdraw(stranger, id).andExpect(status().isNotFound());
        assertThat(plans(stranger)).isEmpty();
        assertThat(plan(farmer, id).get("areaSquareMetres").asInt()).isEqualTo(100);
        save(farmer, UUID.randomUUID(), plan(UUID.randomUUID(), "MAIZE", 100)).andExpect(status().isNotFound());
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(textBlock = """
            fieldId,          null
            fieldId,          '"x"'
            season,           null
            season,           '"SPRING"'
            seasonYear,       null
            seasonYear,       2026.5
            seasonYear,       1999
            seasonYear,       2999
            crop,             null
            crop,             '"OTHER"'
            areaSquareMetres, null
            areaSquareMetres, 0
            areaSquareMetres, -5
            areaSquareMetres, 1e99
            version,          '"x"'
            """)
    void explainsWhichValueIsWrong(String input, String value) throws Exception {
        ObjectNode plan = plan(newField(1000), "MAIZE", 100);
        plan.set(input, json.readTree(value));
        save(farmer, id, plan).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value(input));
        assertThat(plans(farmer)).isEmpty();
    }

    static <T> List<T> together(List<Callable<T>> requests) throws Exception {
        try (ExecutorService pool = Executors.newFixedThreadPool(requests.size())) {
            List<T> results = new ArrayList<>();
            for (Future<T> result : pool.invokeAll(requests)) {
                results.add(result.get());
            }
            return results;
        }
    }
}
