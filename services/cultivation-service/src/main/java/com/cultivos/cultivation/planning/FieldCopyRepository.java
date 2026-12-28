package com.cultivos.cultivation.planning;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
class FieldCopyRepository {

    private final JdbcClient jdbc;

    FieldCopyRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<FieldCopy> find(UUID fieldId) {
        return jdbc.sql("SELECT * FROM cultivation.field_copy WHERE field_id = ?").param(fieldId)
                .query(FieldCopy.class).optional();
    }

    /** Other changes to this field and its plans wait until the transaction ends. */
    Optional<FieldCopy> findAndLock(UUID fieldId) {
        return jdbc.sql("SELECT * FROM cultivation.field_copy WHERE field_id = ? FOR UPDATE").param(fieldId)
                .query(FieldCopy.class).optional();
    }

    /** Works without a row to lock, so saving and deleting the same field never overlap. */
    void lockId(UUID fieldId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))").param(fieldId.toString())
                .query((row, number) -> true).single();
    }

    boolean isDeleted(UUID fieldId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM cultivation.deleted_field WHERE field_id = ?)").param(fieldId)
                .query(Boolean.class).single();
    }

    /** Returns false when the saved copy is the same version or newer. */
    boolean saveIfNewer(FieldCopy field) {
        return jdbc.sql("""
                        INSERT INTO cultivation.field_copy AS saved
                            (field_id, owner_id, area_square_metres, district_id, agrarian_area_id, water_area_id,
                             field_version)
                        VALUES (:fieldId, :ownerId, :area, :districtId, :agrarianAreaId, :waterAreaId, :version)
                        ON CONFLICT (field_id) DO UPDATE SET area_square_metres = excluded.area_square_metres,
                            district_id = excluded.district_id, agrarian_area_id = excluded.agrarian_area_id,
                            water_area_id = excluded.water_area_id, field_version = excluded.field_version
                        WHERE saved.field_version < excluded.field_version
                        """)
                .param("fieldId", field.fieldId()).param("ownerId", field.ownerId())
                .param("area", field.areaSquareMetres()).param("districtId", field.districtId())
                .param("agrarianAreaId", field.agrarianAreaId()).param("waterAreaId", field.waterAreaId())
                .param("version", field.fieldVersion())
                .update() == 1;
    }

    /** History and plans go with the copy. */
    void delete(UUID fieldId) {
        jdbc.sql("INSERT INTO cultivation.deleted_field (field_id) VALUES (?) ON CONFLICT DO NOTHING")
                .param(fieldId).update();
        jdbc.sql("DELETE FROM cultivation.field_copy WHERE field_id = ?").param(fieldId).update();
    }

    /** Returns false when the event was already handled. */
    boolean markConsumed(UUID eventId) {
        return jdbc.sql("INSERT INTO cultivation.consumed_event (event_id) VALUES (?) ON CONFLICT DO NOTHING")
                .param(eventId).update() == 1;
    }
}
