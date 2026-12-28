package com.cultivos.cultivation.totals;

import com.cultivos.cultivation.common.NotFoundException;
import com.cultivos.cultivation.planning.Crop;
import com.cultivos.cultivation.totals.TotalsRepository.CropPlan;
import com.cultivos.cultivation.totals.TotalsRepository.Run;
import com.cultivos.cultivation.totals.TotalsRepository.Total;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/** Adds up what farmers plan to plant, once a day, without revealing any small group. */
@Service
public class TotalsService {

    private static final Logger log = LoggerFactory.getLogger(TotalsService.class);
    private static final ZoneId SRI_LANKA = ZoneId.of("Asia/Colombo");
    private static final LocalTime DAILY_AT = LocalTime.of(2, 0);
    private static final BigDecimal SQUARE_METRES_PER_HECTARE = BigDecimal.valueOf(10_000);
    private static final int KEEP_RUNS = 7;

    private final TotalsRepository repository;

    TotalsService(TotalsRepository repository) {
        this.repository = repository;
    }

    /** Runs the job if no run has finished since the last 02:00, for example because the service was off. */
    @Transactional
    public void runIfDue(Instant now) {
        if (isDue(now)) {
            repository.waitForLock();
            if (isDue(now)) { // Another instance may have finished it while this one waited.
                calculate(now);
            }
        }
    }

    @Transactional
    public void run(Instant now) {
        repository.waitForLock();
        calculate(now);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PlantingTotals get(UUID areaId, SeasonOfYear season) {
        Run run = repository.liveRun().orElseThrow(NotFoundException::new);
        if (!SeasonOfYear.currentAndNext(LocalDate.ofInstant(run.finishedAt(), SRI_LANKA)).contains(season)) {
            throw new NotFoundException(); // An empty answer would wrongly say that nobody plans anything.
        }
        List<Total> totals = repository.totals(run.id(), areaId, season);
        Integer farmers = totals.stream().filter(total -> total.crop() == null && !total.hidden())
                .map(Total::farmerCount).findFirst().orElse(null);
        return new PlantingTotals(areaId, season.season(), season.year(), "FARMER_PLANS", farmers, run.finishedAt(),
                totals.stream().filter(total -> total.crop() != null).sorted(Comparator.comparing(Total::crop))
                        .map(total -> new PlantingTotals.CropTotal(total.crop(), total.hidden(), total.hectares()))
                        .toList());
    }

    private boolean isDue(Instant now) {
        ZonedDateTime time = now.atZone(SRI_LANKA);
        ZonedDateTime today = time.with(DAILY_AT);
        Instant lastDue = (time.isBefore(today) ? today.minusDays(1) : today).toInstant();
        return repository.liveRun().map(run -> run.finishedAt().isBefore(lastDue)).orElse(true);
    }

    private void calculate(Instant now) {
        long start = System.nanoTime();
        List<Total> totals = new ArrayList<>();
        int plans = 0;
        for (SeasonOfYear season : SeasonOfYear.currentAndNext(LocalDate.ofInstant(now, SRI_LANKA))) {
            List<CropPlan> planned = withOneDistrictPerAgrarianArea(repository.plans(season));
            plans += planned.size();
            Map<Crop, List<PlantedArea>> byCrop = new EnumMap<>(Crop.class);
            for (CropPlan plan : planned) {
                byCrop.computeIfAbsent(plan.crop(), crop -> new ArrayList<>()).add(plan.land());
            }
            byCrop.forEach((crop, land) -> totals.addAll(add(season, crop, land)));
            totals.addAll(add(season, null, planned.stream().map(CropPlan::land).toList()));
        }
        repository.publish(UUID.randomUUID(), now, totals);
        repository.deleteAllButNewest(KEEP_RUNS);
        log.info("Planting totals: {} plans, {} totals, {} hidden, {} ms", plans, totals.size(),
                totals.stream().filter(Total::hidden).count(), (System.nanoTime() - start) / 1_000_000);
    }

    /**
     * An agrarian area counts in the district that most of its plans name. They differ only if the reference
     * list moved the area and older copies of fields still name the previous district.
     */
    private static List<CropPlan> withOneDistrictPerAgrarianArea(List<CropPlan> plans) {
        Map<UUID, Map<UUID, Integer>> counts = new HashMap<>();
        for (CropPlan plan : plans) {
            counts.computeIfAbsent(plan.land().agrarianAreaId(), id -> new TreeMap<>())
                    .merge(plan.land().districtId(), 1, Integer::sum);
        }
        Map<UUID, UUID> districts = new HashMap<>();
        counts.forEach((agrarianArea, byDistrict) -> districts.put(agrarianArea,
                Collections.max(byDistrict.entrySet(), Map.Entry.comparingByValue()).getKey()));
        return plans.stream().map(plan -> new CropPlan(plan.crop(),
                plan.land().inDistrict(districts.get(plan.land().agrarianAreaId())))).toList();
    }

    /** One total for each area with at least one plan. */
    private static List<Total> add(SeasonOfYear season, Crop crop, List<PlantedArea> land) {
        Map<Area, Set<UUID>> farmers = new HashMap<>();
        Map<Area, BigDecimal> squareMetres = new HashMap<>();
        for (PlantedArea part : land) {
            for (Area area : VisibleAreas.areasOf(part)) {
                farmers.computeIfAbsent(area, key -> new HashSet<>()).add(part.farmerId());
                squareMetres.merge(area, part.squareMetres(), BigDecimal::add);
            }
        }
        Set<Area> visible = VisibleAreas.choose(land);
        return farmers.keySet().stream().map(area -> visible.contains(area)
                ? new Total(area, season, crop, farmers.get(area).size(),
                        crop == null ? null : hectares(squareMetres.get(area)))
                : new Total(area, season, crop, null, null)).toList();
    }

    private static long hectares(BigDecimal squareMetres) {
        return squareMetres.divide(SQUARE_METRES_PER_HECTARE, 0, RoundingMode.HALF_UP).longValueExact();
    }
}
