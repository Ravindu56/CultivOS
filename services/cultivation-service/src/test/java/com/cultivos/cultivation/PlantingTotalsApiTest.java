package com.cultivos.cultivation;

import com.cultivos.cultivation.totals.TotalsService;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PlantingTotalsApiTest extends ApiTest {

    /** 10:00 in Sri Lanka. The current season is Maha 2026 and the next is Yala 2027. */
    private static final Instant NOW = Instant.parse("2026-12-10T04:30:00Z");
    private static final UUID TANK = UUID.fromString("a0000000-0000-4000-8000-000000000021");

    @Autowired
    TotalsService totals;

    @BeforeEach
    void startWithoutPlans() {
        jdbc.sql("TRUNCATE cultivation.field_copy, cultivation.totals_run CASCADE").update();
    }

    @Test
    @DisplayName("S1-13: four farmers give no figure, and a fifth makes the total appear after the next run")
    void hidesFewerThanFiveFarmers() throws Exception {
        for (int i = 0; i < 4; i++) {
            addPlan(UUID.randomUUID(), "SESAME", 10_000);
        }
        totals.run(NOW);
        for (String area : List.of("", "&areaId=" + TANK, "&areaId=" + AGRARIAN_AREA, "&areaId=" + DISTRICT)) {
            get("MAHA", 2026, area).andExpect(status().isOk())
                    .andExpect(jsonPath("$.crops", hasSize(1))).andExpect(jsonPath("$.crops[0].crop").value("SESAME"))
                    .andExpect(jsonPath("$.crops[0].hidden").value(true))
                    .andExpect(jsonPath("$.crops[0].hectares").doesNotExist())
                    .andExpect(jsonPath("$.farmerCount").doesNotExist());
        }

        addPlan(UUID.randomUUID(), "SESAME", 10_000);
        get("MAHA", 2026, "").andExpect(jsonPath("$.crops[0].hidden").value(true));
        totals.run(NOW);
        for (String area : List.of("", "&areaId=" + TANK, "&areaId=" + AGRARIAN_AREA, "&areaId=" + DISTRICT)) {
            get("MAHA", 2026, area).andExpect(jsonPath("$.crops[0].hidden").value(false))
                    .andExpect(jsonPath("$.crops[0].hectares").value(5))
                    .andExpect(jsonPath("$.farmerCount").value(5));
        }
    }

    @Test
    @DisplayName("S1-14: totals match the shared plans after rounding")
    void addsUpAndRoundsThePlans() throws Exception {
        for (int i = 0; i < 6; i++) {
            UUID owner = UUID.randomUUID();
            addPlan(owner, "MAIZE", 4_166); // 2.4996 ha together
            addPlan(owner, "PADDY", 4_167); // 2.5002 ha together
        }
        addPlan(UUID.randomUUID(), "CHILLI", 90_000);
        totals.run(NOW);

        JsonNode answer = body(get("MAHA", 2026, "&areaId=" + TANK));
        assertThat(answer).isEqualTo(json.readTree("""
                {"areaId":"%s","season":"MAHA","seasonYear":2026,"source":"FARMER_PLANS","farmerCount":7,
                 "refreshedAt":"2026-12-10T04:30:00Z","crops":[{"crop":"PADDY","hidden":false,"hectares":3},
                 {"crop":"MAIZE","hidden":false,"hectares":2},{"crop":"CHILLI","hidden":true}]}""".formatted(TANK)));
        get("MAHA", 2026, "").andExpect(jsonPath("$.areaId").doesNotExist()).andExpect(jsonPath("$.farmerCount").value(7));
    }

    @Test
    @DisplayName("S1-15, S1-20, S1-21: changed, withdrawn, deleted and unfitting plans change the next totals")
    void followsThePlans() throws Exception {
        for (int i = 0; i < 6; i++) {
            addPlan(UUID.randomUUID(), "MAIZE", 10_000);
        }
        UUID plan = addPlan(UUID.randomUUID(), "MAIZE", 10_000);
        UUID field = jdbc.sql("SELECT field_id FROM cultivation.planting_plan WHERE id = ?").param(plan)
                .query(UUID.class).single();
        assertThat(maizeAfterRun()).isEqualTo(7);
        jdbc.sql("UPDATE cultivation.planting_plan SET area_square_metres = 30000 WHERE id = ?").param(plan).update();
        assertThat(maizeAfterRun()).isEqualTo(9);
        jdbc.sql("UPDATE cultivation.planting_plan SET needs_review = true WHERE id = ?").param(plan).update();
        assertThat(maizeAfterRun()).isEqualTo(6);
        jdbc.sql("UPDATE cultivation.planting_plan SET needs_review = false WHERE id = ?").param(plan).update();
        assertThat(maizeAfterRun()).isEqualTo(9);
        waitUntilConsumed(sendDeleted(field, 1));
        assertThat(maizeAfterRun()).isEqualTo(6);
        withdraw(farmer, UUID.randomUUID()).andExpect(status().isNotFound());
        UUID owner = UUID.randomUUID();
        UUID other = addPlan(owner, "MAIZE", 20_000);
        assertThat(maizeAfterRun()).isEqualTo(8);
        withdraw(owner, other).andExpect(status().isNoContent());
        assertThat(maizeAfterRun()).isEqualTo(6);
    }

    @Test
    void coversTheCurrentAndTheNextSeasonOnly() throws Exception {
        totals.run(NOW);
        get("MAHA", 2026, "").andExpect(status().isOk()).andExpect(jsonPath("$.crops", hasSize(0)));
        get("YALA", 2027, "&areaId=" + UUID.randomUUID()).andExpect(status().isOk());
        get("YALA", 2026, "").andExpect(status().isNotFound());
        get("MAHA", 2027, "").andExpect(status().isNotFound());
    }

    @ParameterizedTest(name = "on {0}")
    @CsvSource({"2027-03-31T18:29:59Z, MAHA, 2026, YALA, 2027", "2027-03-31T18:30:00Z, YALA, 2027, MAHA, 2027",
            "2027-08-31T18:29:59Z, YALA, 2027, MAHA, 2027", "2027-08-31T18:30:00Z, MAHA, 2027, YALA, 2028"})
    void seasonsChangeAtMidnightInSriLanka(Instant now, String current, int year, String next, int nextYear)
            throws Exception {
        totals.run(now);
        get(current, year, "").andExpect(status().isOk());
        get(next, nextYear, "").andExpect(status().isOk());
        int covered = 0;
        for (int y = 2025; y <= 2029; y++) {
            for (String season : List.of("MAHA", "YALA")) {
                covered += get(season, y, "").andReturn().getResponse().getStatus() == 200 ? 1 : 0;
            }
        }
        assertThat(covered).isEqualTo(2);
    }

    @Test
    void refusesWrongRequests() throws Exception {
        get("MAHA", 2026, "").andExpect(status().isNotFound()); // No run yet.
        totals.run(NOW);
        for (String query : List.of("", "?season=MAHA", "?season=X&seasonYear=2026", "?season=MAHA&seasonYear=2026&areaId=x")) {
            read(farmer, "/api/v1/planting-totals" + query).andExpect(status().isBadRequest());
        }
        call(null, org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/api/v1/planting-totals?season=MAHA&seasonYear=2026")).andExpect(status().isUnauthorized());
    }

    @Test
    void aFailedRunLeavesThePreviousTotals() throws Exception {
        for (int i = 0; i < 5; i++) {
            addPlan(UUID.randomUUID(), "MAIZE", 10_000);
        }
        assertThat(maizeAfterRun()).isEqualTo(5);
        addPlan(UUID.randomUUID(), "MAIZE", 10_000);
        jdbc.sql("ALTER TABLE cultivation.planting_total ADD CONSTRAINT broken CHECK (area_id IS NOT NULL) NOT VALID").update();
        try {
            assertThatThrownBy(() -> totals.run(NOW.plusSeconds(60))).isInstanceOf(Exception.class);
        } finally {
            jdbc.sql("ALTER TABLE cultivation.planting_total DROP CONSTRAINT broken").update();
        }
        get("MAHA", 2026, "").andExpect(jsonPath("$.crops[0].hectares").value(5))
                .andExpect(jsonPath("$.refreshedAt").value("2026-12-10T04:30:00Z"));
        assertThat(maizeAfterRun()).isEqualTo(6);
    }

    @Test
    void runsOnceAfterTwoInTheMorning() throws Exception {
        String[][] checks = {{"2026-12-10T04:30:00Z", "2026-12-10T04:30:00Z"}, // the first time, at once
                {"2026-12-10T20:29:59Z", "2026-12-10T04:30:00Z"}, // 01:59:59
                {"2026-12-10T20:30:00Z", "2026-12-10T20:30:00Z"}, // 02:00
                {"2026-12-11T20:29:00Z", "2026-12-10T20:30:00Z"}, {"2026-12-15T06:00:00Z", "2026-12-15T06:00:00Z"}}; // after days off
        for (String[] check : checks) {
            totals.runIfDue(Instant.parse(check[0]));
            get("MAHA", 2026, "").andExpect(jsonPath("$.refreshedAt").value(check[1]));
        }
    }

    @Test
    void severalInstancesRunTheJobOnce() throws Exception {
        Callable<Integer> check = () -> {
            totals.runIfDue(NOW);
            return 0;
        };
        PlantingPlanApiTest.together(List.of(check, check, check, check));
        assertThat(runs()).isEqualTo(1);
    }

    @Test
    void keepsTheLastSevenRuns() throws Exception {
        for (int i = 0; i < 9; i++) {
            totals.run(NOW.plusSeconds(i));
        }
        assertThat(runs()).isEqualTo(7);
        get("MAHA", 2026, "").andExpect(jsonPath("$.refreshedAt").value("2026-12-10T04:30:08Z"));
    }

    @Test
    void theDevelopmentCommandRunsTheJobNow() throws Exception {
        var environment = mvc.getDispatcherServlet().getWebApplicationContext().getEnvironment();
        CultivationServiceApplication.runTotals(CultivationServiceApplication.RUN_TOTALS,
                "--DB_URL=" + environment.getProperty("DB_URL"), "--DB_USERNAME=" + environment.getProperty("DB_USERNAME"),
                "--DB_PASSWORD=" + environment.getProperty("DB_PASSWORD")).close();
        assertThat(runs()).isEqualTo(1);
    }

    @Test
    void anAreaListedUnderTwoDistrictsCountsInOne() throws Exception {
        for (int i = 0; i < 12; i++) {
            addPlan(UUID.randomUUID(), "MAIZE", 10_000);
        }
        UUID formerDistrict = UUID.randomUUID();
        jdbc.sql("UPDATE cultivation.field_copy SET district_id = ? WHERE field_id IN "
                + "(SELECT field_id FROM cultivation.field_copy LIMIT 5)").param(formerDistrict).update();
        totals.run(NOW);
        get("MAHA", 2026, "&areaId=" + DISTRICT).andExpect(jsonPath("$.crops[0].hectares").value(12));
        get("MAHA", 2026, "&areaId=" + formerDistrict).andExpect(jsonPath("$.crops", hasSize(0)));
    }

    private Integer maizeAfterRun() throws Exception {
        totals.run(NOW);
        JsonNode crop = body(get("MAHA", 2026, "")).get("crops").get(0);
        assertThat(crop.get("crop").asText()).isEqualTo("MAIZE");
        return crop.get("hectares").asInt();
    }

    private long runs() {
        return jdbc.sql("SELECT count(*) FROM cultivation.totals_run").query(Long.class).single();
    }

    private ResultActions get(String season, int year, String area) throws Exception {
        return read(farmer, "/api/v1/planting-totals?season=" + season + "&seasonYear=" + year + area);
    }

    /** Written directly, because the API accepts seasons around today's date only. */
    private UUID addPlan(UUID owner, String crop, double area) {
        UUID field = UUID.randomUUID();
        UUID plan = UUID.randomUUID();
        jdbc.sql("INSERT INTO cultivation.field_copy VALUES (?, ?, 1000000, ?, ?, ?, 0)")
                .params(field, owner, DISTRICT, AGRARIAN_AREA, TANK).update();
        jdbc.sql("INSERT INTO cultivation.planting_plan (id, owner_id, field_id, season_year, season, crop, area_square_metres) "
                + "VALUES (?, ?, ?, 2026, 'MAHA', ?, ?)").params(plan, owner, field, crop, area).update();
        return plan;
    }
}
