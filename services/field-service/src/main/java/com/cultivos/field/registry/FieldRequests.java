package com.cultivos.field.registry;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** Request bodies: the field details plus one extra value. Classes, because Jackson cannot unwrap into records. */
final class FieldRequests {

    private FieldRequests() {
    }

    static class Create {
        @NotNull(message = "Send an ID for the new field")
        public UUID id;
        @Valid
        @JsonUnwrapped
        public FieldDetails details;
    }

    static class Update {
        @NotNull(message = "Send the version that was last read")
        public Integer version;
        @Valid
        @JsonUnwrapped
        public FieldDetails details;
    }
}
