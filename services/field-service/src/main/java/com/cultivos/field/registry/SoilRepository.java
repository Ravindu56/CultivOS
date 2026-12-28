package com.cultivos.field.registry;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
class SoilRepository {

    private final JdbcClient jdbc;

    SoilRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    SoilRecord insert(UUID fieldId, SoilDetails soil) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO registry.soil_record
                            (id, field_id, tested_on, source, ph, nitrogen, phosphorus, potassium)
                        VALUES (:id, :fieldId, :testedOn, :source, :ph, :nitrogen, :phosphorus, :potassium)
                        """)
                .param("id", id).param("fieldId", fieldId).param("testedOn", soil.testedOn())
                .param("source", soil.source().name()).param("ph", soil.ph()).param("nitrogen", soil.nitrogen())
                .param("phosphorus", soil.phosphorus()).param("potassium", soil.potassium())
                .update();
        return new SoilRecord(id, soil);
    }
}
