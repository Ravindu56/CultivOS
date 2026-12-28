package com.cultivos.field.registry;

import com.cultivos.field.registry.FieldDetails.ClimaticZone;
import com.cultivos.field.registry.FieldDetails.LandType;
import com.cultivos.field.registry.FieldDetails.SizeUnit;
import com.cultivos.field.registry.FieldDetails.StatedSize;
import com.cultivos.field.registry.FieldDetails.Tenure;
import com.cultivos.field.registry.FieldDetails.WaterSource;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Fields in PostgreSQL. PostGIS does all geometry work, so the service never handles shapes itself. */
@Repository
class FieldRepository {

    /** What PostGIS says about a boundary. The last two are only meaningful when it is valid. */
    record BoundaryCheck(boolean valid, boolean insideCountry, double areaSquareMetres) {
    }

    private static final String COLUMNS = """
            id, name, ST_AsGeoJSON(boundary, 15) AS boundary, area_square_metres, land_type, climatic_zone,
            water_source, district_id, agrarian_area_id, water_area_id, tenure, stated_size_value,
            stated_size_unit, version, created_at, updated_at
            """;

    private final JdbcClient jdbc;
    private final ObjectMapper json;

    FieldRepository(JdbcClient jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    BoundaryCheck check(Polygon boundary) {
        return jdbc.sql("""
                        SELECT valid,
                               CASE WHEN valid THEN ST_CoveredBy(shape, (SELECT outline FROM registry.country_outline))
                                    ELSE false END AS inside_country,
                               CASE WHEN valid THEN ST_Area(shape::geography) ELSE 0 END AS area_square_metres
                        FROM (SELECT shape, ST_IsValid(shape) AS valid
                              FROM (SELECT ST_SetSRID(ST_GeomFromGeoJSON(:boundary), 4326) AS shape) AS input) AS checked
                        """)
                .param("boundary", write(boundary))
                .query(BoundaryCheck.class).single();
    }

    /** Returns false when the ID is already used, by anyone. */
    boolean insert(UUID id, UUID ownerId, FieldDetails details, double areaSquareMetres) {
        return bind(jdbc.sql("""
                INSERT INTO registry.field (id, owner_id, name, boundary, area_square_metres, land_type, climatic_zone,
                    water_source, district_id, agrarian_area_id, water_area_id, tenure, stated_size_value,
                    stated_size_unit)
                VALUES (:id, :ownerId, :name, ST_SetSRID(ST_GeomFromGeoJSON(:boundary), 4326), :area, :landType,
                    :climaticZone, :waterSource, :districtId, :agrarianAreaId, :waterAreaId, :tenure, :sizeValue,
                    :sizeUnit)
                ON CONFLICT (id) DO NOTHING
                """), id, ownerId, details, areaSquareMetres).update() == 1;
    }

    /** Returns false when the field is missing, belongs to someone else or has another version. */
    boolean update(UUID id, UUID ownerId, int version, FieldDetails details, double areaSquareMetres) {
        return bind(jdbc.sql("""
                UPDATE registry.field SET name = :name, boundary = ST_SetSRID(ST_GeomFromGeoJSON(:boundary), 4326),
                    area_square_metres = :area, land_type = :landType, climatic_zone = :climaticZone,
                    water_source = :waterSource, district_id = :districtId, agrarian_area_id = :agrarianAreaId,
                    water_area_id = :waterAreaId, tenure = :tenure, stated_size_value = :sizeValue,
                    stated_size_unit = :sizeUnit, version = version + 1, updated_at = now()
                WHERE id = :id AND owner_id = :ownerId AND version = :version
                """), id, ownerId, details, areaSquareMetres).param("version", version).update() == 1;
    }

    Optional<Field> find(UUID id, UUID ownerId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM registry.field WHERE id = :id AND owner_id = :ownerId")
                .param("id", id).param("ownerId", ownerId).query(this::map).optional();
    }

    List<Field> list(UUID ownerId, int page, int size) {
        return jdbc.sql("SELECT " + COLUMNS + """
                         FROM registry.field WHERE owner_id = :ownerId
                        ORDER BY created_at DESC, id LIMIT :size OFFSET :offset
                        """)
                .param("ownerId", ownerId).param("size", size).param("offset", (long) page * size)
                .query(this::map).list();
    }

    long count(UUID ownerId) {
        return jdbc.sql("SELECT count(*) FROM registry.field WHERE owner_id = :ownerId")
                .param("ownerId", ownerId).query(Long.class).single();
    }

    private JdbcClient.StatementSpec bind(JdbcClient.StatementSpec sql, UUID id, UUID ownerId, FieldDetails details,
                                          double areaSquareMetres) {
        StatedSize size = details.statedSize();
        return sql.param("id", id).param("ownerId", ownerId).param("name", details.name())
                .param("boundary", write(details.boundary())).param("area", areaSquareMetres)
                .param("landType", details.landType().name())
                .param("climaticZone", details.climaticZone().name())
                .param("waterSource", details.waterSource().name())
                .param("districtId", details.districtId()).param("agrarianAreaId", details.agrarianAreaId())
                .param("waterAreaId", details.waterAreaId())
                .param("tenure", details.tenure() == null ? null : details.tenure().name())
                .param("sizeValue", size == null ? null : size.value())
                .param("sizeUnit", size == null ? null : size.unit().name());
    }

    private Field map(ResultSet row, int number) throws SQLException {
        String tenure = row.getString("tenure");
        String unit = row.getString("stated_size_unit");
        FieldDetails details = new FieldDetails(row.getString("name"), read(row.getString("boundary")),
                ClimaticZone.valueOf(row.getString("climatic_zone")), LandType.valueOf(row.getString("land_type")),
                WaterSource.valueOf(row.getString("water_source")), row.getObject("district_id", UUID.class),
                row.getObject("agrarian_area_id", UUID.class), row.getObject("water_area_id", UUID.class),
                tenure == null ? null : Tenure.valueOf(tenure),
                unit == null ? null : new StatedSize(row.getBigDecimal("stated_size_value"), SizeUnit.valueOf(unit)));
        return new Field(row.getObject("id", UUID.class), details, row.getDouble("area_square_metres"),
                row.getInt("version"), row.getObject("created_at", OffsetDateTime.class).toInstant(),
                row.getObject("updated_at", OffsetDateTime.class).toInstant());
    }

    private String write(Polygon boundary) {
        try {
            return json.writeValueAsString(boundary);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private Polygon read(String boundary) {
        try {
            return json.readValue(boundary, Polygon.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
