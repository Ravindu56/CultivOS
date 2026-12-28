package com.cultivos.field.registry;

import java.util.UUID;

/** A reference area with its name in one language. */
public record Area(UUID id, AreaType type, String name, UUID parentId) {
}
