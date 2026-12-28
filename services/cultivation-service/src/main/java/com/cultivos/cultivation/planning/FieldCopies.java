package com.cultivos.cultivation.planning;

import com.cultivos.cultivation.common.NotFoundException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/** Keeps the copies of fields up to date, from field-service's answers and from its events. */
@Component
public class FieldCopies {

    private final FieldCopyRepository copies;
    private final PlantingPlanRepository plans;
    private final FieldClient fieldService;
    private final TransactionTemplate transaction;

    FieldCopies(FieldCopyRepository copies, PlantingPlanRepository plans, FieldClient fieldService,
                TransactionTemplate transaction) {
        this.copies = copies;
        this.plans = plans;
        this.fieldService = fieldService;
        this.transaction = transaction;
    }

    /**
     * Makes sure there is a copy and that it belongs to this farmer. Call it outside a transaction, because
     * it may wait for field-service.
     */
    void require(UUID ownerId, UUID fieldId, String token) {
        if (copies.find(fieldId).isEmpty()) {
            refresh(ownerId, fieldId, token);
        }
        // Still missing when the field was deleted while field-service was answering.
        copies.find(fieldId).filter(copy -> copy.ownerId().equals(ownerId)).orElseThrow(NotFoundException::new);
    }

    /** Reads the field again. Returns false when the copy was already up to date. */
    boolean refresh(UUID ownerId, UUID fieldId, String token) {
        FieldCopy latest = fieldService.get(ownerId, fieldId, token);
        return Boolean.TRUE.equals(transaction.execute(status -> save(latest)));
    }

    /** For use inside a transaction. The field can be gone since it was last read. */
    FieldCopy lock(UUID ownerId, UUID fieldId) {
        return copies.findAndLock(fieldId).filter(copy -> copy.ownerId().equals(ownerId))
                .orElseThrow(NotFoundException::new);
    }

    @Transactional
    public void changed(UUID eventId, FieldCopy field) {
        if (copies.markConsumed(eventId)) {
            save(field);
        }
    }

    @Transactional
    public void deleted(UUID eventId, UUID fieldId) {
        if (copies.markConsumed(eventId)) {
            copies.lockId(fieldId);
            copies.delete(fieldId);
        }
    }

    /** Ignores older versions and deleted fields. */
    private boolean save(FieldCopy field) {
        copies.lockId(field.fieldId());
        if (copies.isDeleted(field.fieldId()) || !copies.saveIfNewer(field)) {
            return false;
        }
        plans.review(field.fieldId());
        return true;
    }
}
