package com.cultivos.field.registry;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.UUID;

/** What the farmer enters about a field. */
public record FieldDetails(
        @NotBlank(message = "Enter a name")
        @Size(max = 80, message = "Use at most 80 characters")
        @Pattern(regexp = "\\P{Cntrl}*", message = "Remove line breaks and control characters")
        String name,
        @NotNull(message = "Draw the boundary") Polygon boundary,
        @NotNull(message = "Choose the climatic zone") ClimaticZone climaticZone,
        @NotNull(message = "Choose the land type") LandType landType,
        @NotNull(message = "Choose the water source") WaterSource waterSource,
        @NotNull(message = "Choose the district") UUID districtId,
        @NotNull(message = "Choose the agrarian service area") UUID agrarianAreaId,
        UUID waterAreaId,
        Tenure tenure,
        @Valid StatedSize statedSize) {

    public enum LandType { PADDY_LAND, HIGHLAND }

    public enum ClimaticZone { WET, INTERMEDIATE, DRY }

    public enum WaterSource { RAIN, MAJOR_SCHEME, TANK_OR_ANICUT, WELL_OR_PUMP }

    public enum Tenure { OWN, PERMIT, SHARECROPPED, LEASED_OR_ROTATED, OTHER }

    public enum SizeUnit { ACRE, HECTARE, PADDY_BUSHEL_SOWN, SEED_KG_SOWN }

    /** The size in the farmer's own terms. It is shown back unchanged and never used in calculations. */
    public record StatedSize(
            @NotNull(message = "Enter the size")
            @Positive(message = "The size must be more than zero")
            @Digits(integer = 9, fraction = 6, message = "Use at most 9 digits and 6 decimals")
            BigDecimal value,
            @NotNull(message = "Choose the unit") SizeUnit unit) {

        /** Treats 2 and 2.0 as the same size. */
        @Override
        public boolean equals(Object other) {
            return other instanceof StatedSize size && unit == size.unit && value.compareTo(size.value) == 0;
        }

        @Override
        public int hashCode() {
            return 31 * value.stripTrailingZeros().hashCode() + unit.hashCode();
        }
    }
}
