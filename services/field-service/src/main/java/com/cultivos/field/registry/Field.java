package com.cultivos.field.registry;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

import java.time.Instant;
import java.util.UUID;

/** A saved field as returned by the API. */
public record Field(UUID id, @JsonUnwrapped FieldDetails details, double areaSquareMetres,
                    SoilRecord latestSoil, int version, Instant createdAt, Instant updatedAt) {
}
