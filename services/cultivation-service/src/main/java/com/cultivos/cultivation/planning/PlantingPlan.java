package com.cultivos.cultivation.planning;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** A saved plan as returned by the API. */
public record PlantingPlan(UUID id, UUID fieldId, Season season, int seasonYear, Crop crop,
                           BigDecimal areaSquareMetres, int version, boolean needsReview, Instant updatedAt) {

    /** What the farmer sends. A new plan has no version. */
    public record Input(
            @NotNull(message = "Choose a field") UUID fieldId,
            @NotNull(message = "Choose the season") Season season,
            @NotNull(message = "Enter the year") Integer seasonYear,
            @NotNull(message = "Choose a crop") Crop crop,
            @NotNull(message = "Enter the area") @Positive(message = "The area must be more than 0")
            @Digits(integer = 7, fraction = 15, message = "This number is too long")
            BigDecimal areaSquareMetres,
            Integer version) {
    }

    boolean hasContentOf(Input input) {
        return fieldId.equals(input.fieldId()) && isInSeasonOf(input) && crop == input.crop()
                && areaSquareMetres.compareTo(input.areaSquareMetres()) == 0;
    }

    boolean isInSeasonOf(Input input) {
        return season == input.season() && seasonYear == input.seasonYear();
    }
}
