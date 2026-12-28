package com.cultivos.field;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class FieldApiTest extends ApiTest {

    @Test
    void savesAndReturnsEverythingTheFarmerEntered() throws Exception {
        ObjectNode sent = newField().put("tenure", "SHARECROPPED").put("name", "වැව ළඟ කුඹුර");

        JsonNode saved = body(create(farmer, sent).andExpect(status().isCreated()));

        sent.fields().forEachRemaining(entry ->
                assertThat(saved.get(entry.getKey())).as(entry.getKey()).isEqualTo(entry.getValue()));
        assertThat(saved.get("version").asInt()).isZero();
        // Nothing else is returned, for example the owner.
        assertThat(saved.size()).isEqualTo(sent.size() + 4);
        assertThat(saved.has("areaSquareMetres") && saved.has("createdAt") && saved.has("updatedAt")).isTrue();
        assertThat(body(read(farmer, "/api/v1/fields/" + sent.get("id").asText()).andExpect(status().isOk())))
                .isEqualTo(saved);
    }

    @Test
    void leavesOutOptionalValuesThatWereNotEntered() throws Exception {
        ObjectNode field = newField();
        field.remove("waterAreaId");

        create(farmer, field).andExpect(status().isCreated())
                .andExpect(jsonPath("$.waterAreaId").doesNotExist())
                .andExpect(jsonPath("$.tenure").doesNotExist())
                .andExpect(jsonPath("$.statedSize").doesNotExist())
                .andExpect(jsonPath("$.latestSoil").doesNotExist());
    }

    @Test
    @DisplayName("S1-6: sending the same field twice creates one")
    void repeatedCreateIsSafe() throws Exception {
        ObjectNode field = newField();
        field.putObject("statedSize").put("value", 2).put("unit", "ACRE");
        JsonNode first = body(create(farmer, field).andExpect(status().isCreated()));

        JsonNode second = body(create(farmer, field).andExpect(status().isOk()));

        assertThat(second).isEqualTo(first);
        read(farmer, "/api/v1/fields").andExpect(jsonPath("$.total").value(1));
    }

    @Test
    @DisplayName("S1-6: sending the same field many times at once creates one")
    void simultaneousCreatesAreSafe() throws Exception {
        ObjectNode field = newField();
        Callable<Integer> send = () -> create(farmer, field).andReturn().getResponse().getStatus();
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<Integer> statuses = pool.invokeAll(java.util.Collections.nCopies(8, send)).stream()
                    .map(FieldApiTest::result).toList();
            assertThat(statuses).containsOnly(200, 201).containsOnlyOnce(201);
        }
        read(farmer, "/api/v1/fields").andExpect(jsonPath("$.total").value(1));
    }

    @Test
    void anIdCannotBeReusedForOtherContentOrByAnotherFarmer() throws Exception {
        ObjectNode field = newField();
        create(farmer, field).andExpect(status().isCreated());

        create(farmer, field.deepCopy().put("name", "Other")).andExpect(status().isConflict());
        String own = body(create(farmer, field.deepCopy().put("name", "Other"))).get("message").asText();
        String others = body(create(UUID.randomUUID(), field).andExpect(status().isConflict())).get("message").asText();
        assertThat(others).isEqualTo(own);
    }

    @Test
    @DisplayName("S1-7: another farmer's field returns 404, the same as a missing one")
    void hidesOtherFarmersFields() throws Exception {
        ObjectNode field = newField();
        create(farmer, field).andExpect(status().isCreated());
        String id = field.get("id").asText();
        UUID stranger = UUID.randomUUID();

        JsonNode foreign = body(read(stranger, "/api/v1/fields/" + id).andExpect(status().isNotFound()));
        JsonNode missing = body(read(stranger, "/api/v1/fields/" + UUID.randomUUID()).andExpect(status().isNotFound()));
        read(stranger, "/api/v1/fields/not-an-id").andExpect(status().isNotFound());
        update(stranger, id, field.put("version", 0).put("name", "Taken")).andExpect(status().isNotFound());
        read(stranger, "/api/v1/fields").andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.items", hasSize(0)));

        assertThat(foreign.get("message")).isEqualTo(missing.get("message"));
        read(farmer, "/api/v1/fields/" + id).andExpect(jsonPath("$.name").value("Tank field"));
    }

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource({"2, PADDY_BUSHEL_SOWN", "2.50, PADDY_BUSHEL_SOWN", "0.125, SEED_KG_SOWN", "123456789.123456, ACRE"})
    @DisplayName("S1-17: a size in the farmer's own unit is shown back unchanged and does not affect the area")
    void keepsTheStatedSize(String value, String unit) throws Exception {
        ObjectNode field = newField();
        double area = body(create(farmer, field)).get("areaSquareMetres").asDouble();
        field.put("id", UUID.randomUUID().toString());
        field.putObject("statedSize").put("value", new java.math.BigDecimal(value)).put("unit", unit);

        create(farmer, field).andExpect(status().isCreated());

        String raw = read(farmer, "/api/v1/fields/" + field.get("id").asText())
                .andExpect(jsonPath("$.areaSquareMetres").value(area))
                .andExpect(jsonPath("$.statedSize.unit").value(unit))
                .andReturn().getResponse().getContentAsString();
        assertThat(raw).contains("\"value\":" + value + ",");
    }

    @Test
    void changesAFieldAndRecalculatesItsArea() throws Exception {
        ObjectNode field = newField().put("tenure", "OWN");
        JsonNode before = body(create(farmer, field));
        field.remove("tenure");
        field.put("version", 0).put("name", "Smaller").set("boundary", json.readTree(
                ring("[80.600,7.900],[80.6005,7.900],[80.6005,7.901],[80.600,7.901],[80.600,7.900]")));

        JsonNode after = body(update(farmer, field.get("id").asText(), field).andExpect(status().isOk()));

        assertThat(after.get("version").asInt()).isEqualTo(1);
        assertThat(after.get("name").asText()).isEqualTo("Smaller");
        assertThat(after.has("tenure")).isFalse();
        assertThat(after.get("areaSquareMetres").asDouble())
                .isCloseTo(before.get("areaSquareMetres").asDouble() / 2, org.assertj.core.data.Percentage.withPercentage(0.1));
        assertThat(after.get("createdAt")).isEqualTo(before.get("createdAt"));
    }

    @Test
    void anOutdatedVersionIsRefusedButARepeatedChangeIsNot() throws Exception {
        ObjectNode field = newField();
        create(farmer, field);
        String id = field.get("id").asText();
        ObjectNode first = field.deepCopy().put("version", 0).put("name", "First");
        update(farmer, id, first).andExpect(status().isOk());

        update(farmer, id, field.deepCopy().put("version", 0).put("name", "Second")).andExpect(status().isConflict());
        update(farmer, id, first).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));

        read(farmer, "/api/v1/fields/" + id).andExpect(jsonPath("$.name").value("First"));
    }

    @Test
    void listsNewestFirstInPages() throws Exception {
        for (String name : List.of("One", "Two", "Three")) {
            create(farmer, newField().put("name", name)).andExpect(status().isCreated());
        }

        read(farmer, "/api/v1/fields?size=2").andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].name").value("Three"));
        read(farmer, "/api/v1/fields?size=2&page=1").andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].name").value("One"));
        read(farmer, "/api/v1/fields?size=100&page=2147483647").andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)));
    }

    @ParameterizedTest
    @CsvSource({"size=0, size", "size=101, size", "page=-1, page", "page=x, page"})
    void refusesInvalidPages(String query, String input) throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/fields?" + query)
                        .header("Authorization", "Bearer " + TestIssuer.farmer(farmer)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value(input));
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource(textBlock = """
            id,             null
            name,           null
            name,           '"  "'
            name,           '"a\\u0000b"'
            boundary,       null
            landType,       null
            landType,       '"SWAMP"'
            landType,       1
            climaticZone,   null
            waterSource,    '"IRRIGATED"'
            districtId,     null
            districtId,     '"x"'
            tenure,         '"RENTED"'
            statedSize,     '"big"'
            """)
    void explainsWhichValueIsWrong(String input, String value) throws Exception {
        ObjectNode field = newField();
        field.set(input, json.readTree(value));

        create(farmer, field).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value(startsWith(input)));
    }

    @ParameterizedTest
    @CsvSource({"0, ACRE", "-1, ACRE", "1.1234567, ACRE", "1234567890, ACRE"})
    void refusesAnImpossibleStatedSize(String value, String unit) throws Exception {
        ObjectNode field = newField();
        field.putObject("statedSize").put("value", new java.math.BigDecimal(value)).put("unit", unit);

        create(farmer, field).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("statedSize.value"));
    }

    @Test
    void refusesANameThatIsTooLongAndAnUpdateWithoutAVersion() throws Exception {
        create(farmer, newField().put("name", "x".repeat(81))).andExpect(status().isBadRequest());
        ObjectNode field = newField();
        create(farmer, field);
        update(farmer, field.get("id").asText(), field).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("version"));
        update(farmer, field.get("id").asText(), field.put("version", 0.5)).andExpect(status().isBadRequest());
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource({"districtId, " + "a0000000-0000-4000-8000-000000000011", "agrarianAreaId, a0000000-0000-4000-8000-000000000013",
            "agrarianAreaId, a0000000-0000-4000-8000-000000000021", "waterAreaId, a0000000-0000-4000-8000-000000000001",
            "waterAreaId, 00000000-0000-4000-8000-000000000000"})
    void refusesAreasOfTheWrongTypeOrDistrict(String input, String area) throws Exception {
        create(farmer, newField().put(input, area)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value(input));
    }

    @Test
    void aFieldKeepsAClosedAreaButNewFieldsCannotChooseIt() throws Exception {
        ObjectNode field = newField();
        create(farmer, field).andExpect(status().isCreated());
        jdbc.sql("UPDATE registry.area SET active = false WHERE id = ?::uuid").param(TANK_A).update();
        try {
            create(farmer, newField()).andExpect(status().isBadRequest());
            update(farmer, field.get("id").asText(), field.put("version", 0).put("name", "Renamed"))
                    .andExpect(status().isOk());
        } finally {
            jdbc.sql("UPDATE registry.area SET active = true WHERE id = ?::uuid").param(TANK_A).update();
        }
    }

    private static <T> T result(Future<T> future) {
        try {
            return future.get();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
