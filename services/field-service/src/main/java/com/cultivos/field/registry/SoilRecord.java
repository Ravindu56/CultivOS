package com.cultivos.field.registry;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

import java.util.UUID;

/** A saved soil record as returned by the API. */
public record SoilRecord(UUID id, @JsonUnwrapped SoilDetails details) {
}
