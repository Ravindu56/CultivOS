package com.cultivos.field.registry;

import com.cultivos.field.common.ConflictException;
import com.cultivos.field.common.InvalidInputException;
import com.cultivos.field.common.NotFoundException;
import com.cultivos.field.events.Outbox;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

@Service
class FieldService {

    static final double MIN_SQUARE_METRES = 25;
    static final double MAX_SQUARE_METRES = 1_000_000; // 100 hectares

    record Saved(Field field, boolean created) {
    }

    record Page(List<Field> items, long total) {
    }

    private static final ZoneId SRI_LANKA = ZoneId.of("Asia/Colombo");
    private static final LocalDate EARLIEST_SOIL_TEST = LocalDate.of(1950, 1, 1);

    private final FieldRepository fields;
    private final AreaRepository areas;
    private final SoilRepository soil;
    private final Outbox outbox;

    FieldService(FieldRepository fields, AreaRepository areas, SoilRepository soil, Outbox outbox) {
        this.fields = fields;
        this.areas = areas;
        this.soil = soil;
        this.outbox = outbox;
    }

    /** Safe to repeat: the same request returns the field that was already saved. */
    @Transactional
    Saved create(UUID ownerId, UUID id, FieldDetails details) {
        double area = checkBoundary(details.boundary());
        checkAreas(details, null);
        boolean created = fields.insert(id, ownerId, details, area);
        // The message is the same when another farmer owns the ID, so it reveals nothing about them.
        Field field = fields.find(id, ownerId)
                .filter(saved -> created || saved.details().equals(details))
                .orElseThrow(() -> new ConflictException("This ID is already used for a different field"));
        if (created) {
            publish(FieldEvent.Changed.of(ownerId, field));
        }
        return new Saved(field, created);
    }

    @Transactional
    Field update(UUID ownerId, UUID id, int version, FieldDetails details) {
        Field current = lock(ownerId, id);
        double area = checkBoundary(details.boundary());
        checkAreas(details, current.details());
        boolean updated = fields.update(id, ownerId, version, details, area);
        Field latest = get(ownerId, id);
        // A repeated request finds its own change already saved. That is a success, not a conflict.
        if (!updated && !latest.details().equals(details)) {
            throw new ConflictException("The field changed after it was read. Load it again");
        }
        if (updated && placeChanged(current.details(), details)) {
            publish(FieldEvent.Changed.of(ownerId, latest));
        }
        return latest;
    }

    /** Soil records go with the field. Other services remove what they hold when they get the event. */
    @Transactional
    void delete(UUID ownerId, UUID id) {
        Field field = lock(ownerId, id);
        fields.delete(id);
        publish(FieldEvent.Deleted.of(field));
    }

    @Transactional
    SoilRecord addSoilRecord(UUID ownerId, UUID fieldId, SoilDetails details) {
        lock(ownerId, fieldId);
        if (!details.hasAnyValue()) {
            throw new InvalidInputException("ph", "Enter at least one of pH, nitrogen, phosphorus or potassium");
        }
        if (details.testedOn().isAfter(LocalDate.now(SRI_LANKA))) {
            throw new InvalidInputException("testedOn", "The test date is in the future");
        }
        if (details.testedOn().isBefore(EARLIEST_SOIL_TEST)) {
            throw new InvalidInputException("testedOn", "Check the year of the test");
        }
        return soil.insert(fieldId, details);
    }

    Field get(UUID ownerId, UUID id) {
        return fields.find(id, ownerId).orElseThrow(NotFoundException::new);
    }

    Page list(UUID ownerId, int page, int size) {
        return new Page(fields.list(ownerId, page, size), fields.count(ownerId));
    }

    private Field lock(UUID ownerId, UUID id) {
        return fields.findAndLock(id, ownerId).orElseThrow(NotFoundException::new);
    }

    private void publish(FieldEvent event) {
        outbox.add(event.eventId(), event.topic(), event.fieldId().toString(), event);
    }

    /** Other services only need to know about the boundary and the areas, not about a new name. */
    private static boolean placeChanged(FieldDetails before, FieldDetails after) {
        return !before.boundary().equals(after.boundary())
                || !before.districtId().equals(after.districtId())
                || !before.agrarianAreaId().equals(after.agrarianAreaId())
                || !Objects.equals(before.waterAreaId(), after.waterAreaId());
    }

    private double checkBoundary(Polygon boundary) {
        boundary.check();
        FieldRepository.BoundaryCheck check = fields.check(boundary);
        if (!check.valid()) {
            throw new InvalidInputException("boundary", "The boundary lines cross or touch. Move a corner");
        }
        if (!check.insideCountry()) {
            throw new InvalidInputException("boundary", "The field must be inside Sri Lanka");
        }
        if (check.areaSquareMetres() < MIN_SQUARE_METRES) {
            throw new InvalidInputException("boundary", "The field is smaller than 25 square metres");
        }
        if (check.areaSquareMetres() > MAX_SQUARE_METRES) {
            throw new InvalidInputException("boundary", "The field is larger than 100 hectares");
        }
        return check.areaSquareMetres();
    }

    private void checkAreas(FieldDetails details, FieldDetails current) {
        checkArea("districtId", details.districtId(), AreaType.DISTRICT, null,
                current == null ? null : current.districtId());
        checkArea("agrarianAreaId", details.agrarianAreaId(), AreaType.AGRARIAN_AREA, details.districtId(),
                current == null ? null : current.agrarianAreaId());
        if (details.waterAreaId() != null) {
            checkArea("waterAreaId", details.waterAreaId(), AreaType.WATER_AREA, null,
                    current == null ? null : current.waterAreaId());
        }
    }

    /** A field can keep an area that was closed after it was chosen, but nobody can newly choose it. */
    private void checkArea(String input, UUID id, AreaType type, UUID parentId, UUID currentId) {
        areas.find(id)
                .filter(area -> area.type() == type)
                .filter(area -> area.active() || Objects.equals(id, currentId))
                .filter(area -> parentId == null || parentId.equals(area.parentId()))
                .orElseThrow(() -> new InvalidInputException(input, parentId == null
                        ? "Choose an area from the list" : "Choose an area inside the chosen district"));
    }
}
