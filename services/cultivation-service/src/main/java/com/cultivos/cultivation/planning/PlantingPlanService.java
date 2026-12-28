package com.cultivos.cultivation.planning;

import com.cultivos.cultivation.common.ConflictException;
import com.cultivos.cultivation.common.InvalidInputException;
import com.cultivos.cultivation.common.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
class PlantingPlanService {

    record Saved(PlantingPlan plan, boolean created) {
    }

    private static class TooLargeException extends RuntimeException {
    }

    private final FieldCopies fields;
    private final PlantingPlanRepository plans;
    private final TransactionTemplate transaction;

    PlantingPlanService(FieldCopies fields, PlantingPlanRepository plans, TransactionTemplate transaction) {
        this.fields = fields;
        this.plans = plans;
        this.transaction = transaction;
    }

    List<PlantingPlan> list(UUID ownerId, Season season, int seasonYear) {
        return plans.list(ownerId, season, seasonYear);
    }

    /** Safe to repeat: the same request returns the plan that was already saved. */
    Saved save(UUID ownerId, UUID id, PlantingPlan.Input input, String token) {
        int thisYear = Seasons.currentYear();
        if (input.seasonYear() < thisYear - 1 || input.seasonYear() > thisYear + 1) {
            throw new InvalidInputException("seasonYear", "Choose a season from last year to next year");
        }
        fields.require(ownerId, input.fieldId(), token);
        try {
            return transaction.execute(status -> store(ownerId, id, input));
        } catch (TooLargeException e) {
            // The farmer may have just redrawn the field, before the event about it arrived.
            if (fields.refresh(ownerId, input.fieldId(), token)) {
                try {
                    return transaction.execute(status -> store(ownerId, id, input));
                } catch (TooLargeException stillTooLarge) {
                    // Answered below.
                }
            }
            throw new InvalidInputException("areaSquareMetres", "The plans for this season are larger than the field");
        }
    }

    void withdraw(UUID ownerId, UUID id) {
        transaction.executeWithoutResult(status -> {
            UUID fieldId = plans.find(id, ownerId).orElseThrow(NotFoundException::new).fieldId();
            fields.lock(ownerId, fieldId);
            if (!plans.delete(id)) {
                throw new NotFoundException();
            }
            plans.review(fieldId);
        });
    }

    private Saved store(UUID ownerId, UUID id, PlantingPlan.Input input) {
        FieldCopy field = fields.lock(ownerId, input.fieldId());
        PlantingPlan current = plans.find(id, ownerId).orElse(null);
        if (current == null && (input.version() != null || plans.exists(id))) {
            throw new NotFoundException(); // Withdrawn, or another farmer's.
        }
        if (current != null) {
            if (current.hasContentOf(input)) {
                return new Saved(current, false);
            }
            if (input.version() == null || input.version() != current.version()) {
                throw new ConflictException("The plan changed after it was read. Load it again");
            }
            if (!current.fieldId().equals(input.fieldId())) {
                throw new InvalidInputException("fieldId", "A plan cannot move to another field");
            }
        }
        List<PlantingPlan> others = plans.others(id, input);
        if (others.stream().anyMatch(plan -> plan.crop() == input.crop())) {
            throw new ConflictException("This field already has a plan for this crop and season");
        }
        if (!fits(field, others, input) && !isReduction(current, input)) {
            throw new TooLargeException();
        }
        if (current != null) {
            plans.update(id, input);
        } else if (!plans.insert(id, ownerId, input)) {
            throw new NotFoundException(); // Used at the same moment for another field.
        }
        plans.review(field.fieldId());
        return new Saved(plans.find(id, ownerId).orElseThrow(), current == null);
    }

    private static boolean fits(FieldCopy field, List<PlantingPlan> others, PlantingPlan.Input input) {
        BigDecimal total = others.stream().map(PlantingPlan::areaSquareMetres)
                .reduce(input.areaSquareMetres(), BigDecimal::add);
        return total.compareTo(field.areaSquareMetres().add(PlantingPlanRepository.ROUNDING)) <= 0;
    }

    /**
     * After a field shrinks, several plans may each need a smaller area. Every step in that direction is
     * allowed, or the farmer could not correct them one at a time.
     */
    private static boolean isReduction(PlantingPlan current, PlantingPlan.Input input) {
        return current != null && current.isInSeasonOf(input)
                && input.areaSquareMetres().compareTo(current.areaSquareMetres()) < 0;
    }
}
