package com.cultivos.field;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Runs the SQL of tools/demo-data. It fails when that SQL no longer matches the tables of this service. */
class DemoDataTest extends ApiTest {

    private static final Path SCRIPTS = Path.of("../../tools/demo-data");

    @Autowired
    JdbcTemplate template;
    @Autowired
    TransactionTemplate transaction;

    @BeforeEach
    void startEmpty() {
        jdbc.sql("TRUNCATE registry.field CASCADE").update();
    }

    /** Reading through the API also proves that every land type, zone and water source is one the service knows. */
    @Test
    void everyDemoFarmerCanReadTheirFields() throws Exception {
        load();
        List<UUID> owners = jdbc.sql("SELECT DISTINCT owner_id FROM registry.field").query(UUID.class).list();
        int fields = 0;
        for (UUID owner : owners) {
            JsonNode page = body(read(owner, "/api/v1/fields").andExpect(status().isOk()));
            assertThat(page.get("items")).hasSizeBetween(1, 3);
            fields += page.get("items").size();
        }

        assertThat(owners).hasSize(120);
        assertThat(fields).isEqualTo(160);
    }

    /** The rules that the service applies to a field drawn by a farmer. */
    @Test
    void theFieldsKeepTheRulesOfTheService() {
        load();

        assertThat(count("""
                SELECT count(*) FROM registry.field, registry.country_outline
                WHERE NOT ST_CoveredBy(boundary, outline)""")).as("outside the country").isZero();
        assertThat(count("""
                SELECT count(*) FROM registry.field
                WHERE abs(area_square_metres / ST_Area(boundary::geography) - 1) > 0.001""")).as("wrong area").isZero();
        assertThat(count("""
                SELECT count(*) FROM registry.field f JOIN registry.area a ON a.id = f.agrarian_area_id
                    LEFT JOIN registry.area w ON w.id = f.water_area_id
                WHERE a.type <> 'AGRARIAN_AREA' OR a.parent_id <> f.district_id OR w.type <> 'WATER_AREA'"""))
                .as("areas that do not belong together").isZero();
        assertThat(count("""
                SELECT count(*) FROM registry.field a JOIN registry.field b ON a.id < b.id
                WHERE ST_Intersects(a.boundary, b.boundary)""")).as("fields on top of each other").isZero();
    }

    @Test
    void loadingTwiceGivesTheSameData() {
        load();
        List<String> first = rows();
        load();

        assertThat(rows()).hasSize(160).isEqualTo(first);
    }

    @Test
    void removesOnlyDemoData() throws Exception {
        String field = body(create(farmer, newField())).get("id").asText();
        load();
        run("field-service/remove.sql");

        assertThat(jdbc.sql("SELECT id::text FROM registry.field").query(String.class).list()).containsExactly(field);
    }

    @Test
    void refusesADatabaseWithOtherFarmers() throws Exception {
        create(farmer, newField()).andExpect(status().isCreated());

        assertThatThrownBy(() -> run("field-service/guard.sql")).hasMessageContaining("other farmers");
    }

    /** Every demo starts with the test farmer of Keycloak drawing a field, and somebody may load the data again. */
    @ParameterizedTest
    @ValueSource(strings = {"00000000-0000-4000-8000-000000000001", "d0000000-0000-4000-8000-000000000001"})
    void acceptsFieldsOfTestAndDemoFarmers(UUID owner) throws Exception {
        create(owner, newField()).andExpect(status().isCreated());

        assertThatCode(() -> run("field-service/guard.sql")).doesNotThrowAnyException();
    }

    private void load() {
        run("field-service/remove.sql", "farmers.sql", "field-service/load.sql");
    }

    /** In one transaction, like the command. */
    private void run(String... scripts) {
        StringBuilder sql = new StringBuilder();
        for (String script : scripts) {
            sql.append(read(script)).append('\n');
        }
        transaction.executeWithoutResult(status -> template.execute(sql.toString()));
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    private List<String> rows() {
        return jdbc.sql("SELECT f::text FROM registry.field f ORDER BY id").query(String.class).list();
    }

    private static String read(String script) {
        try {
            return Files.readString(SCRIPTS.resolve(script));
        } catch (IOException e) {
            throw new AssertionError("tools/demo-data/" + script + " is missing", e);
        }
    }
}
