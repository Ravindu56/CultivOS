package com.cultivos.cultivation.totals;

import com.cultivos.cultivation.planning.Crop;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
class TotalsRepository {

    record CropPlan(Crop crop, PlantedArea land) {
    }

    /** No crop: the number of farmers with any plan. Hidden rows have no numbers. */
    record Total(Area area, SeasonOfYear season, Crop crop, Integer farmerCount, Long hectares) {

        boolean hidden() {
            return farmerCount == null;
        }
    }

    record Run(UUID id, Instant finishedAt) {
    }

    private final JdbcClient jdbc;
    private final JdbcTemplate batch;

    TotalsRepository(JdbcClient jdbc, JdbcTemplate batch) {
        this.jdbc = jdbc;
        this.batch = batch;
    }

    /** Only one instance of the service may run the job at a time. The lock ends with the transaction. */
    void waitForLock() {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtext('cultivation.totals_run'))").query((row, n) -> true).single();
    }

    /** Plans that fit their field. */
    List<CropPlan> plans(SeasonOfYear season) {
        return jdbc.sql("""
                        SELECT p.crop, p.owner_id, f.district_id, f.agrarian_area_id, f.water_area_id,
                               p.area_square_metres
                        FROM cultivation.planting_plan p JOIN cultivation.field_copy f USING (field_id)
                        WHERE p.season = ? AND p.season_year = ? AND NOT p.needs_review
                        """)
                .params(season.season().name(), season.year())
                .query((row, number) -> new CropPlan(Crop.valueOf(row.getString("crop")), new PlantedArea(
                        row.getObject("owner_id", UUID.class), row.getObject("district_id", UUID.class),
                        row.getObject("agrarian_area_id", UUID.class), row.getObject("water_area_id", UUID.class),
                        row.getBigDecimal("area_square_metres"))))
                .list();
    }

    /** Readers see the new run when the transaction ends, and the previous one until then. */
    void publish(UUID runId, Instant finishedAt, List<Total> totals) {
        jdbc.sql("UPDATE cultivation.totals_run SET live = false WHERE live").update();
        jdbc.sql("INSERT INTO cultivation.totals_run (id, finished_at, live) VALUES (?, ?, true)")
                .params(runId, Timestamp.from(finishedAt)).update();
        batch.batchUpdate("""
                INSERT INTO cultivation.planting_total
                    (run_id, area_id, season_year, season, crop, farmer_count, hectares, hidden)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, totals, 1_000, (row, total) -> {
            row.setObject(1, runId);
            row.setObject(2, total.area().id(), java.sql.Types.OTHER);
            row.setInt(3, total.season().year());
            row.setString(4, total.season().season().name());
            row.setString(5, total.crop() == null ? null : total.crop().name());
            row.setObject(6, total.farmerCount(), java.sql.Types.INTEGER);
            row.setObject(7, total.hectares(), java.sql.Types.BIGINT);
            row.setBoolean(8, total.hidden());
        });
    }

    void deleteAllButNewest(int runs) {
        jdbc.sql("""
                DELETE FROM cultivation.totals_run WHERE NOT live AND id NOT IN (
                    SELECT id FROM cultivation.totals_run ORDER BY live DESC, finished_at DESC LIMIT ?)
                """).param(runs).update();
    }

    Optional<Run> liveRun() {
        return jdbc.sql("SELECT id, finished_at FROM cultivation.totals_run WHERE live")
                .query((row, number) -> new Run(row.getObject("id", UUID.class),
                        row.getObject("finished_at", OffsetDateTime.class).toInstant())).optional();
    }

    List<Total> totals(UUID runId, UUID areaId, SeasonOfYear season) {
        return jdbc.sql("""
                        SELECT crop, farmer_count, hectares FROM cultivation.planting_total
                        WHERE run_id = ? AND area_id IS NOT DISTINCT FROM ?::uuid AND season_year = ? AND season = ?
                        """)
                .params(runId, areaId == null ? null : areaId.toString(), season.year(), season.season().name())
                .query((row, number) -> new Total(null, season,
                        row.getString("crop") == null ? null : Crop.valueOf(row.getString("crop")),
                        row.getObject("farmer_count", Integer.class), row.getObject("hectares", Long.class)))
                .list();
    }
}
