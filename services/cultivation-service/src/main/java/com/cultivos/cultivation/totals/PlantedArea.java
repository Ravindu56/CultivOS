package com.cultivos.cultivation.totals;

import java.math.BigDecimal;
import java.util.UUID;

/** Land that one farmer plans to plant in one place. The water area can be null. */
record PlantedArea(UUID farmerId, UUID districtId, UUID agrarianAreaId, UUID waterAreaId, BigDecimal squareMetres) {

    PlantedArea inDistrict(UUID district) {
        return new PlantedArea(farmerId, district, agrarianAreaId, waterAreaId, squareMetres);
    }
}
