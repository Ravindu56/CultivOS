package com.cultivos.cultivation.planning;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Follows changes and deletions in field-service. Kafka does not keep the order between the two topics, and an
 * event can arrive twice. {@link FieldCopies} handles both.
 */
@Component
class FieldEventListener {

    private record Changed(UUID eventId, UUID fieldId, UUID ownerId, BigDecimal areaSquareMetres, UUID districtId,
                           UUID agrarianAreaId, UUID waterAreaId, int version) {
    }

    private record Deleted(UUID eventId, UUID fieldId) {
    }

    private final FieldCopies fields;
    private final ObjectMapper json;

    FieldEventListener(FieldCopies fields, ObjectMapper json) {
        this.fields = fields;
        this.json = json;
    }

    @KafkaListener(topics = "field.changed")
    void changed(String event) throws JsonProcessingException {
        Changed field = json.readValue(event, Changed.class);
        fields.changed(field.eventId(), new FieldCopy(field.fieldId(), field.ownerId(), field.areaSquareMetres(),
                field.districtId(), field.agrarianAreaId(), field.waterAreaId(), field.version()));
    }

    @KafkaListener(topics = "field.deleted")
    void deleted(String event) throws JsonProcessingException {
        Deleted field = json.readValue(event, Deleted.class);
        fields.deleted(field.eventId(), field.fieldId());
    }
}
