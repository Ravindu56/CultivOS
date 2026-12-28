package com.cultivos.cultivation.planning;

import java.math.BigDecimal;
import java.util.UUID;

/** What this service keeps about a field that belongs to field-service. */
record FieldCopy(UUID fieldId, UUID ownerId, BigDecimal areaSquareMetres, UUID districtId, UUID agrarianAreaId,
                 UUID waterAreaId, int fieldVersion) {
}
