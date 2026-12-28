package com.cultivos.cultivation.planning;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Lock the field copy before changing its plans. */
@Repository
class PlantingPlanRepository {

    /** Square metres that rounding in the app may add. */
    static final BigDecimal ROUNDING = new BigDecimal("0.01");

    private final JdbcClient jdbc;

    PlantingPlanRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<PlantingPlan> find(UUID id, UUID ownerId) {
        return jdbc.sql("SELECT * FROM cultivation.planting_plan WHERE id = ? AND owner_id = ?")
                .params(id, ownerId).query(this::map).optional();
    }

    boolean exists(UUID id) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM cultivation.planting_plan WHERE id = ?)").param(id)
                .query(Boolean.class).single();
    }

    List<PlantingPlan> list(UUID ownerId, Season season, int seasonYear) {
        return jdbc.sql("""
                        SELECT * FROM cultivation.planting_plan WHERE owner_id = ? AND season = ? AND season_year = ?
                        ORDER BY updated_at DESC, id
                        """)
                .params(ownerId, season.name(), seasonYear).query(this::map).list();
    }

    /** All plans for the same field and season except this one. */
    List<PlantingPlan> others(UUID id, PlantingPlan.Input input) {
        return jdbc.sql("""
                        SELECT * FROM cultivation.planting_plan
                        WHERE field_id = ? AND season = ? AND season_year = ? AND id <> ?
                        """)
                .params(input.fieldId(), input.season().name(), input.seasonYear(), id).query(this::map).list();
    }

    /** Returns false when the ID is already used. */
    boolean insert(UUID id, UUID ownerId, PlantingPlan.Input input) {
        return jdbc.sql("""
                        INSERT INTO cultivation.planting_plan
                            (id, owner_id, field_id, season, season_year, crop, area_square_metres)
                        VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (id) DO NOTHING
                        """)
                .params(id, ownerId, input.fieldId(), input.season().name(), input.seasonYear(), input.crop().name(),
                        input.areaSquareMetres())
                .update() == 1;
    }

    void update(UUID id, PlantingPlan.Input input) {
        jdbc.sql("""
                        UPDATE cultivation.planting_plan SET season = ?, season_year = ?, crop = ?,
                            area_square_metres = ?, version = version + 1, updated_at = now()
                        WHERE id = ?
                        """)
                .params(input.season().name(), input.seasonYear(), input.crop().name(), input.areaSquareMetres(), id)
                .update();
    }

    boolean delete(UUID id) {
        return jdbc.sql("DELETE FROM cultivation.planting_plan WHERE id = ?").param(id).update() == 1;
    }

    /**
     * Marks the plans of every season that no longer fits the field, and clears the mark when it fits again.
     * The version stays the same, because the farmer's own values did not change.
     */
    void review(UUID fieldId) {
        jdbc.sql("""
                        UPDATE cultivation.planting_plan AS plan SET needs_review = season.too_large
                        FROM (SELECT p.season_year, p.season,
                                     sum(p.area_square_metres) > max(f.area_square_metres) + :rounding AS too_large
                              FROM cultivation.planting_plan p JOIN cultivation.field_copy f USING (field_id)
                              WHERE p.field_id = :fieldId GROUP BY p.season_year, p.season) AS season
                        WHERE plan.field_id = :fieldId AND plan.season_year = season.season_year
                          AND plan.season = season.season AND plan.needs_review <> season.too_large
                        """)
                .param("fieldId", fieldId).param("rounding", ROUNDING).update();
    }

    private PlantingPlan map(ResultSet row, int number) throws SQLException {
        return new PlantingPlan(row.getObject("id", UUID.class), row.getObject("field_id", UUID.class),
                Season.valueOf(row.getString("season")), row.getInt("season_year"), Crop.valueOf(row.getString("crop")),
                row.getBigDecimal("area_square_metres"), row.getInt("version"), row.getBoolean("needs_review"),
                row.getObject("updated_at", OffsetDateTime.class).toInstant());
    }
}
