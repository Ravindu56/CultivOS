package com.cultivos.cultivation.totals;

import com.cultivos.cultivation.planning.Crop;
import com.cultivos.cultivation.planning.Season;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Totals for one area as returned by the API. */
public record PlantingTotals(UUID areaId, Season season, int seasonYear, String source, Integer farmerCount,
                             Instant refreshedAt, List<CropTotal> crops) {

    public record CropTotal(Crop crop, boolean hidden, Long hectares) {
    }
}
