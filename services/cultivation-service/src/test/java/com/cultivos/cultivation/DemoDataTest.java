package com.cultivos.cultivation;

import com.cultivos.cultivation.totals.TotalsService;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs the SQL of tools/demo-data. It fails when that SQL no longer matches the tables of this service. */
class DemoDataTest extends ApiTest {

    private static final Path SCRIPTS = Path.of("../../tools/demo-data");
    private static final String DISTRICT_A = area(1);
    private static final String AGRARIAN_AREA_B = area(12);
    private static final String TANK_A = area(21);
    private static final String TANK_B = area(22);
    private static final String TANK_C = area(23);
    private static final String TANK_H = area(28);

    @Autowired
    TotalsService totals;
    @Autowired
    JdbcTemplate template;
    @Autowired
    TransactionTemplate transaction;

    @BeforeEach
    void startEmpty() {
        jdbc.sql("TRUNCATE cultivation.field_copy, cultivation.totals_run CASCADE").update();
    }

    @Test
    @DisplayName("S1-24: the demo data shows situations D1 to D8")
    void showsEverySituation() throws Exception {
        load();

        assertThat(crop(TANK_A, "PADDY")).as("D1: planned by most farmers").isEqualTo("15 ha");
        assertThat(crop(TANK_A, "MAIZE")).as("D2: exactly five farmers").isEqualTo("2 ha");
        assertThat(crop(TANK_A, "SESAME")).as("D3: four farmers").isEqualTo("hidden");
        assertThat(farmers(TANK_H)).as("D5: fewer than five farmers with any plan").isNull();
        assertThat(crop(TANK_C, "GREEN_GRAM")).as("D6: nine farmers, hidden to protect three others").isEqualTo("hidden");
        assertThat(crop(AGRARIAN_AREA_B, "GREEN_GRAM")).as("D6: the area that holds both").isEqualTo("5 ha");
        assertThat(crop(DISTRICT_A, "SESAME")).as("D7: hidden for the tank, visible for the district").isEqualTo("5 ha");
        assertThat(farmers(TANK_B)).as("D8: each farmer counts once").isEqualTo(15);
        assertThat(fields(TANK_B)).as("D8: with more fields than farmers").isEqualTo(27);

        run("cultivation-service/fifth-farmer.sql");
        totals.run(Instant.now());

        assertThat(crop(TANK_A, "SESAME")).as("D4: a fifth farmer makes the figure appear").isEqualTo("3 ha");
    }

    @Test
    void has120FarmersWith160FieldsInBothSeasons() {
        load();

        assertThat(count("SELECT count(DISTINCT owner_id) FROM cultivation.field_copy")).isEqualTo(120);
        assertThat(count("SELECT count(*) FROM cultivation.field_copy")).isEqualTo(160);
        for (String season : List.of("MAHA", "YALA")) {
            assertThat(count("SELECT count(DISTINCT field_id) FROM cultivation.planting_plan JOIN cultivation.planting_total "
                    + "USING (season, season_year) WHERE season = '" + season + "'")).as(season).isEqualTo(160);
        }
        assertThat(count("SELECT count(*) FROM cultivation.planting_plan p JOIN cultivation.field_copy f USING (field_id) "
                + "WHERE p.owner_id <> f.owner_id OR p.area_square_metres > f.area_square_metres")).isZero();
    }

    /** The command prints these lines. Each situation has to be there, or a missing one would look correct. */
    @Test
    void theCheckConfirmsEverySituation() {
        load();

        assertThat(check()).allSatisfy(line -> assertThat(line).startsWith("ok"))
                .extracting(line -> line.replaceAll(".*\\b(D\\d)\\b.*", "$1")).containsOnly("D1", "D2", "D3", "D5", "D6", "D7", "D8");

        run("cultivation-service/fifth-farmer.sql");
        totals.run(Instant.now());

        assertThat(check()).singleElement().asString().startsWith("ok").contains("D4");
    }

    /** The totals always cover one Yala and one Maha, but which years they belong to depends on the date. */
    @Test
    void showsEverySituationInEveryMonthOfTheYear() {
        load();
        for (int month = 1; month <= 12; month++) {
            totals.run(Instant.parse("%d-%02d-15T06:00:00Z".formatted(YEAR, month)));

            assertThat(check()).as("month %d", month).allMatch(line -> line.startsWith("ok"));
            assertThat(count("SELECT count(DISTINCT season) FROM cultivation.planting_total JOIN cultivation.totals_run "
                    + "ON id = run_id WHERE live")).as("seasons with plans in month %d", month).isEqualTo(2);
        }
    }

    @Test
    void theCheckNoticesWhenASituationIsLost() {
        load();
        jdbc.sql("DELETE FROM cultivation.planting_plan WHERE id = (SELECT id FROM cultivation.planting_plan "
                + "JOIN cultivation.field_copy USING (field_id) JOIN cultivation.planting_total USING (season, season_year) "
                + "WHERE season = 'YALA' AND planting_plan.crop = 'MAIZE' AND water_area_id = ?::uuid LIMIT 1)")
                .param(TANK_A).update();
        totals.run(Instant.now());

        assertThat(check()).filteredOn(line -> !line.startsWith("ok")).singleElement().asString().contains("D2");
    }

    @Test
    void theCheckFailsWithoutTotals() {
        assertThat(check()).isNotEmpty().noneMatch(line -> line.startsWith("ok"));
    }

    @Test
    void loadingTwiceGivesTheSameData() {
        load();
        List<String> first = rows();
        load();

        assertThat(rows()).hasSizeGreaterThan(400).isEqualTo(first);
    }

    @Test
    void removesOnlyDemoData() {
        UUID field = addField(UUID.randomUUID());
        load();
        run("cultivation-service/fifth-farmer.sql", "cultivation-service/remove.sql");

        assertThat(jdbc.sql("SELECT field_id FROM cultivation.field_copy").query(UUID.class).list()).containsExactly(field);
        assertThat(count("SELECT count(*) FROM cultivation.planting_plan")).isZero();
    }

    @Test
    void refusesADatabaseWithOtherFarmers() {
        addField(UUID.randomUUID());

        assertThatThrownBy(() -> run("cultivation-service/guard.sql")).hasMessageContaining("other farmers");
    }

    /** Every demo starts with the test farmer of Keycloak drawing a field, and somebody may load the data again. */
    @ParameterizedTest
    @ValueSource(strings = {"00000000-0000-4000-8000-000000000001", "d0000000-0000-4000-8000-000000000001"})
    void acceptsFieldsOfTestAndDemoFarmers(UUID owner) {
        addField(owner);

        assertThatCode(() -> run("cultivation-service/guard.sql")).doesNotThrowAnyException();
    }

    private void load() {
        run("cultivation-service/remove.sql", "farmers.sql", "cultivation-service/load.sql");
        totals.run(Instant.now());
    }

    /** In one transaction, like the command. */
    private void run(String... scripts) {
        StringBuilder sql = new StringBuilder();
        for (String script : scripts) {
            sql.append(read(script)).append('\n');
        }
        transaction.executeWithoutResult(status -> template.execute(sql.toString()));
    }

    private List<String> check() {
        return template.queryForList(read("cultivation-service/check.sql"), String.class);
    }

    /** What a farmer sees for this crop in the Yala season that the totals cover. */
    private String crop(String area, String crop) throws Exception {
        for (JsonNode total : yala(area).get("crops")) {
            if (total.get("crop").asText().equals(crop)) {
                return total.get("hidden").asBoolean() ? "hidden" : total.get("hectares") + " ha";
            }
        }
        return "not planned";
    }

    private Integer farmers(String area) throws Exception {
        JsonNode count = yala(area).get("farmerCount");
        return count == null ? null : count.asInt();
    }

    private JsonNode yala(String area) throws Exception {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Colombo"));
        int year = today.getMonthValue() < 9 ? today.getYear() : today.getYear() + 1;
        return body(read(farmer, "/api/v1/planting-totals?season=YALA&seasonYear=" + year + "&areaId=" + area));
    }

    private long fields(String tank) {
        return jdbc.sql("SELECT count(*) FROM cultivation.field_copy WHERE water_area_id = ?::uuid").param(tank)
                .query(Long.class).single();
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    private List<String> rows() {
        return jdbc.sql("SELECT f::text FROM cultivation.field_copy f UNION ALL SELECT p::text FROM cultivation.planting_plan p "
                + "ORDER BY 1").query(String.class).list();
    }

    private UUID addField(UUID owner) {
        UUID field = UUID.randomUUID();
        jdbc.sql("INSERT INTO cultivation.field_copy VALUES (?, ?, 5000, ?, ?, NULL, 0)")
                .params(field, owner, DISTRICT, AGRARIAN_AREA).update();
        return field;
    }

    private static String read(String script) {
        try {
            return Files.readString(SCRIPTS.resolve(script));
        } catch (IOException e) {
            throw new AssertionError("tools/demo-data/" + script + " is missing", e);
        }
    }

    private static String area(int number) {
        return "a0000000-0000-4000-8000-%012d".formatted(number);
    }
}
