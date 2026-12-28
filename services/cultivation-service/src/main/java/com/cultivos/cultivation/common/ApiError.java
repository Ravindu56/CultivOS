package com.cultivos.cultivation.common;

import java.time.Instant;
import java.util.List;

/** The error body shared by all CultivOS services. */
public record ApiError(int status, String message, List<FieldError> errors, Instant timestamp) {

    public record FieldError(String field, String message) {
    }

    public static ApiError of(int status, String message, FieldError... errors) {
        return new ApiError(status, message, List.of(errors), Instant.now());
    }
}
