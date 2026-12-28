package com.cultivos.field.registry;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Repository
class AreaRepository {

    record Reference(UUID id, AreaType type, UUID parentId, boolean active) {
    }

    private static final Map<String, String> NAME_COLUMNS = Map.of("en", "name_en", "si", "name_si", "ta", "name_ta");

    private final JdbcClient jdbc;

    AreaRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Active areas in name order. {@code language} must be en, si or ta. */
    List<Area> list(AreaType type, UUID parentId, String language) {
        return jdbc.sql("""
                        SELECT id, type, %s AS name, parent_id FROM registry.area
                        WHERE active AND type = :type AND (:parentId::uuid IS NULL OR parent_id = :parentId::uuid)
                        ORDER BY name, id
                        """.formatted(NAME_COLUMNS.get(language)))
                .param("type", type.name()).param("parentId", parentId)
                .query(Area.class).list();
    }

    Optional<Reference> find(UUID id) {
        return jdbc.sql("SELECT id, type, parent_id, active FROM registry.area WHERE id = :id")
                .param("id", id).query(Reference.class).optional();
    }
}
