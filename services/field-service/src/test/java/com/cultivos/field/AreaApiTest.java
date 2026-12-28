package com.cultivos.field;

import com.fasterxml.jackson.databind.JsonNode;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AreaApiTest extends ApiTest {

    @Autowired
    Flyway flyway;

    @Test
    void listsAreasInsideAParent() throws Exception {
        read(farmer, "/api/v1/areas?type=DISTRICT").andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].name").value("District A"))
                .andExpect(jsonPath("$[0].parentId").doesNotExist());
        read(farmer, "/api/v1/areas?type=AGRARIAN_AREA&parentId=" + DISTRICT_B).andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].id").value(AGRARIAN_C))
                .andExpect(jsonPath("$[0].parentId").value(DISTRICT_B));
        read(farmer, "/api/v1/areas?type=WATER_AREA").andExpect(jsonPath("$", hasSize(8)));
        read(farmer, "/api/v1/areas?type=WATER_AREA&parentId=" + UUID.randomUUID()).andExpect(jsonPath("$", hasSize(0)));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            en                | Tank A
            si                | A වැව
            ta                | குளம் A
            si-LK,en;q=0.5    | A වැව
            fr                | Tank A
            """)
    void usesTheRequestedLanguage(String header, String name) throws Exception {
        call(TestIssuer.farmer(farmer), get("/api/v1/areas?type=WATER_AREA").header("Accept-Language", header))
                .andExpect(jsonPath("$[0].name").value(name));
    }

    @ParameterizedTest
    @CsvSource({"''", "?type=VILLAGE", "?type=DISTRICT&parentId=x"})
    void refusesWrongQueries(String query) throws Exception {
        read(farmer, "/api/v1/areas" + query).andExpect(status().isBadRequest());
    }

    @Test
    void loadingAgainRestoresNamesAndKeepsRemovedAreasInactive() throws Exception {
        UUID removed = UUID.randomUUID();
        jdbc.sql("INSERT INTO registry.area VALUES (?, 'DISTRICT', 'Old', 'Old', 'Old', NULL, true)").param(removed).update();
        jdbc.sql("UPDATE registry.area SET name_en = 'Wrong' WHERE id = ?::uuid").param(DISTRICT_A).update();
        // Flyway repeats the load when the checksum of the file differs from the recorded one.
        jdbc.sql("UPDATE registry.flyway_schema_history SET checksum = 0 WHERE description = 'Load areas'").update();

        assertThat(flyway.migrate().migrationsExecuted).isEqualTo(1);

        JsonNode districts = body(read(farmer, "/api/v1/areas?type=DISTRICT"));
        assertThat(districts.findValuesAsText("name")).containsExactly("District A", "District B");
        assertThat(jdbc.sql("SELECT active FROM registry.area WHERE id = ?").param(removed).query(Boolean.class).single())
                .isFalse();
        assertThat(flyway.migrate().migrationsExecuted).isZero();
    }
}
