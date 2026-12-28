package com.cultivos.cultivation.totals;

import com.cultivos.cultivation.planning.Season;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
class PlantingTotalsController {

    private final TotalsService totals;

    PlantingTotalsController(TotalsService totals) {
        this.totals = totals;
    }

    /** An area without plans and an unknown area give the same answer: no crops. */
    @GetMapping("/api/v1/planting-totals")
    PlantingTotals get(@RequestParam(required = false) UUID areaId, @RequestParam Season season,
                       @RequestParam int seasonYear) {
        return totals.get(areaId, new SeasonOfYear(season, seasonYear));
    }
}
