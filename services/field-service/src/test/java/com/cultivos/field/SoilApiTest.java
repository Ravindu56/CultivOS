package com.cultivos.field;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SoilApiTest extends ApiTest {

    private String fieldId;

    @BeforeEach
    void addField() throws Exception {
        ObjectNode field = newField();
        create(farmer, field).andExpect(status().isCreated());
        fieldId = field.get("id").asText();
    }

    @Test
    void returnsTheSavedRecordWithTheField() throws Exception {
        JsonNode saved = body(addSoil(farmer, fieldId, """
                {"testedOn": "2026-03-01", "source": "LABORATORY", "ph": 6.5, "nitrogen": 0, "potassium": 80.25}""")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.phosphorus").doesNotExist()));

        JsonNode field = body(read(farmer, "/api/v1/fields/" + fieldId));
        assertThat(field.get("latestSoil")).isEqualTo(saved);
        assertThat(field.get("version").asInt()).isZero();
        read(farmer, "/api/v1/fields").andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].latestSoil.id").value(saved.get("id").asText()));
    }

    @Test
    void theNewestTestDateIsCurrentWhateverTheOrderOfEntry() throws Exception {
        addSoil(farmer, fieldId, soil("2026-03-01", 6)).andExpect(status().isCreated());
        addSoil(farmer, fieldId, soil("2024-01-01", 5)).andExpect(status().isCreated());
        read(farmer, "/api/v1/fields/" + fieldId).andExpect(jsonPath("$.latestSoil.ph").value(6));

        // A second record for the same day corrects the first.
        addSoil(farmer, fieldId, soil("2026-03-01", 7)).andExpect(status().isCreated());
        read(farmer, "/api/v1/fields/" + fieldId).andExpect(jsonPath("$.latestSoil.ph").value(7));
        read(farmer, "/api/v1/fields").andExpect(jsonPath("$.items", hasSize(1)));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', quoteCharacter = '~', textBlock = """
            {"testedOn":"2026-03-01","source":"FIELD_KIT"}                    | ph
            {"testedOn":"2026-03-01","source":"FIELD_KIT","ph":null}          | ph
            {"testedOn":"2026-03-01","source":"FIELD_KIT","ph":2.99}          | ph
            {"testedOn":"2026-03-01","source":"FIELD_KIT","ph":10.01}         | ph
            {"testedOn":"2026-03-01","source":"FIELD_KIT","ph":"acid"}        | ph
            {"testedOn":"2026-03-01","source":"FIELD_KIT","nitrogen":-0.1}    | nitrogen
            {"testedOn":"2026-03-01","source":"FIELD_KIT","phosphorus":-1}    | phosphorus
            {"testedOn":"2026-03-01","source":"FIELD_KIT","potassium":1e9}    | potassium
            {"testedOn":"2026-03-01","source":"GUESS","ph":6}                 | source
            {"testedOn":"2026-03-01","ph":6}                                  | source
            {"testedOn":"2026-02-30","source":"FIELD_KIT","ph":6}             | testedOn
            {"testedOn":"0026-03-01","source":"FIELD_KIT","ph":6}             | testedOn
            {"source":"FIELD_KIT","ph":6}                                     | testedOn
            """)
    void refusesWrongValues(String soil, String input) throws Exception {
        addSoil(farmer, fieldId, soil).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasSize(1))).andExpect(jsonPath("$.errors[0].field").value(input));
        read(farmer, "/api/v1/fields/" + fieldId).andExpect(jsonPath("$.latestSoil").doesNotExist());
    }

    @Test
    void acceptsTheLimitsAndTodayButNotTomorrow() throws Exception {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Colombo"));
        addSoil(farmer, fieldId, soil(today.toString(), 3)).andExpect(status().isCreated());
        addSoil(farmer, fieldId, soil(today.toString(), 10)).andExpect(status().isCreated());
        addSoil(farmer, fieldId, soil(today.plusDays(1).toString(), 6)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("testedOn"));
    }

    @Test
    void anotherFarmerCannotAddARecord() throws Exception {
        addSoil(UUID.randomUUID(), fieldId, soil("2026-03-01", 6)).andExpect(status().isNotFound());
        addSoil(farmer, UUID.randomUUID().toString(), soil("2026-03-01", 6)).andExpect(status().isNotFound());
        read(farmer, "/api/v1/fields/" + fieldId).andExpect(jsonPath("$.latestSoil").doesNotExist());
    }

    @Test
    void aDeletedFieldIsGoneEverywhere() throws Exception {
        addSoil(farmer, fieldId, soil("2026-03-01", 6)).andExpect(status().isCreated());
        remove(UUID.randomUUID(), fieldId).andExpect(status().isNotFound());
        read(farmer, "/api/v1/fields/" + fieldId).andExpect(status().isOk());

        remove(farmer, fieldId).andExpect(status().isNoContent());

        read(farmer, "/api/v1/fields/" + fieldId).andExpect(status().isNotFound());
        read(farmer, "/api/v1/fields").andExpect(jsonPath("$.total").value(0));
        update(farmer, fieldId, newField().put("version", 0)).andExpect(status().isNotFound());
        addSoil(farmer, fieldId, soil("2026-03-01", 6)).andExpect(status().isNotFound());
        remove(farmer, fieldId).andExpect(status().isNotFound());
        assertThat(jdbc.sql("SELECT count(*) FROM registry.soil_record WHERE field_id = ?::uuid")
                .param(fieldId).query(Long.class).single()).isZero();
    }

    private static String soil(String testedOn, int ph) {
        return "{\"testedOn\":\"%s\",\"source\":\"FIELD_KIT\",\"ph\":%d}".formatted(testedOn, ph);
    }
}
