package com.cultivos.field.registry;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Soil test values. Nutrients are in mg/kg. */
public record SoilDetails(
        @NotNull(message = "Enter the test date") LocalDate testedOn,
        @NotNull(message = "Choose how the soil was tested") Source source,
        @DecimalMin(value = "3", message = PH_RANGE) @DecimalMax(value = "10", message = PH_RANGE)
        @Digits(integer = 6, fraction = 3, message = DECIMALS)
        BigDecimal ph,
        @PositiveOrZero(message = NOT_NEGATIVE) @Digits(integer = 6, fraction = 3, message = DECIMALS)
        BigDecimal nitrogen,
        @PositiveOrZero(message = NOT_NEGATIVE) @Digits(integer = 6, fraction = 3, message = DECIMALS)
        BigDecimal phosphorus,
        @PositiveOrZero(message = NOT_NEGATIVE) @Digits(integer = 6, fraction = 3, message = DECIMALS)
        BigDecimal potassium) {

    private static final String PH_RANGE = "pH must be from 3 to 10";
    private static final String NOT_NEGATIVE = "Use 0 or more";
    private static final String DECIMALS = "Use at most 6 digits and 3 decimals";

    public enum Source { LABORATORY, FIELD_KIT }

    boolean hasAnyValue() {
        return ph != null || nitrogen != null || phosphorus != null || potassium != null;
    }
}
