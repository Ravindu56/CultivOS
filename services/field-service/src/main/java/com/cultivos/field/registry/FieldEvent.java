package com.cultivos.field.registry;

import java.time.Instant;
import java.util.UUID;

/** Events other services receive about fields. They never contain the boundary or the farmer's own words. */
sealed interface FieldEvent {

    UUID eventId();

    UUID fieldId();

    String topic();

    record Changed(UUID eventId, UUID fieldId, UUID ownerId, double areaSquareMetres, UUID districtId,
                   UUID agrarianAreaId, UUID waterAreaId, int version, Instant occurredAt) implements FieldEvent {

        static Changed of(UUID ownerId, Field field) {
            FieldDetails details = field.details();
            return new Changed(UUID.randomUUID(), field.id(), ownerId, field.areaSquareMetres(), details.districtId(),
                    details.agrarianAreaId(), details.waterAreaId(), field.version(), field.updatedAt());
        }

        @Override
        public String topic() {
            return "field.changed";
        }
    }

    record Deleted(UUID eventId, UUID fieldId, int version, Instant occurredAt) implements FieldEvent {

        /** Uses the next version, so a deletion is always newer than the last change. */
        static Deleted of(Field field) {
            return new Deleted(UUID.randomUUID(), field.id(), field.version() + 1, Instant.now());
        }

        @Override
        public String topic() {
            return "field.deleted";
        }
    }
}
