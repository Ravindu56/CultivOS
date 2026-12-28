package com.cultivos.cultivation.totals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeout;

/**
 * Checks {@link VisibleAreas} with plain linear algebra, which shares nothing with its graph method. Based on
 * architecture/checks/planting_totals.py in CultivOS-Spec, with two additions: farmers have several fields, and
 * the attacker can combine any number of totals.
 */
class VisibleAreasTest {

    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 4})
    @DisplayName("S1-22: no group of one to four farmers can be worked out, and nothing is hidden without need")
    void revealsNoSmallGroup(long seed) {
        Random random = new Random(seed);
        int shown = 0;
        int hiddenToProtect = 0;
        for (int i = 0; i < 250; i++) {
            List<PlantedArea> land = randomLand(random);
            Set<Area> visible = VisibleAreas.choose(land);
            assertThat(revealsSmallGroup(land, visible)).as("seed %d, case %d: %s", seed, i, land).isFalse();
            shown += visible.size();
            for (Area area : allAreas(land)) {
                if (!visible.contains(area) && farmersIn(land, area) >= 5) {
                    hiddenToProtect++;
                    Set<Area> more = new HashSet<>(visible);
                    more.add(area);
                    assertThat(revealsSmallGroup(land, more)).as("%s is hidden without need", area).isTrue();
                }
            }
        }
        System.out.printf("Seed %d: %d areas shown, %d hidden only to protect others%n", seed, shown, hiddenToProtect);
        assertThat(shown).as("the simulation must reach the difficult cases").isGreaterThan(250);
        assertThat(hiddenToProtect).as("the simulation must reach the difficult cases").isGreaterThan(50);
    }

    @ParameterizedTest(name = "{0} farmers")
    @CsvSource({"4, false", "5, true"})
    void fiveFarmersAreEnough(int farmers, boolean shown) {
        List<PlantedArea> land = new ArrayList<>();
        plant(land, farmers, id(1), id(11), id(21));
        assertThat(VisibleAreas.choose(land)).hasSize(shown ? 4 : 0);
    }

    @Test
    void aFarmerWithSeveralFieldsCountsOnce() {
        UUID farmer = UUID.randomUUID();
        List<PlantedArea> land = new ArrayList<>();
        plant(land, 3, id(1), id(11), id(21));
        for (int i = 0; i < 5; i++) {
            land.add(new PlantedArea(farmer, id(1), id(11), id(21), BigDecimal.TEN));
        }
        assertThat(VisibleAreas.choose(land)).isEmpty();
        plant(land, 1, id(1), id(11), id(21));
        assertThat(VisibleAreas.choose(land)).hasSize(4);
    }

    /** The rule first written in the specification hid only the two small districts here. */
    @Test
    void twoSmallDistrictsCannotBeWorkedOutTogether() {
        List<PlantedArea> land = new ArrayList<>();
        int[] farmers = {20, 10, 2, 2};
        for (int i = 0; i < farmers.length; i++) {
            plant(land, farmers[i], id(1 + i), id(11 + i), null);
        }
        assertThat(VisibleAreas.choose(land)).contains(Area.COUNTRY, new Area(Area.Type.DISTRICT, id(1)))
                .doesNotContain(new Area(Area.Type.DISTRICT, id(2)));
    }

    @Test
    void nothingPlannedMeansNothingToShow() {
        assertThat(VisibleAreas.choose(List.of())).isEmpty();
    }

    /** The more thinly farmers are spread, the more groups there are to protect. */
    @ParameterizedTest(name = "{0} plans, {1} farmers, {2} water areas")
    @CsvSource({"100000, 80000, 15000", "100000, 80000, 2000", "20000, 15000, 15000", "4000, 3000, 15000", "1000, 800, 15000"})
    void isFastEnoughForTheWholeCountry(int plans, int farmers, int waterAreas) {
        List<PlantedArea> land = country(new Random(5), plans, farmers, waterAreas);
        long start = System.nanoTime();
        Set<Area> visible = assertTimeout(Duration.ofSeconds(20), () -> VisibleAreas.choose(land));
        System.out.printf("%d plans, %d water areas: %d of %d areas shown, %d ms%n", plans, waterAreas, visible.size(),
                allAreas(land).size(), (System.nanoTime() - start) / 1_000_000);
    }

    /** About the size of Sri Lanka: 25 districts and 560 agrarian areas. A few places have most of the farmers. */
    static List<PlantedArea> country(Random random, int plans, int farmers, int waterAreas) {
        List<UUID> people = IntStream.range(0, farmers).mapToObj(i -> new UUID(9, i)).toList();
        List<PlantedArea> land = new ArrayList<>();
        for (int i = 0; i < plans; i++) {
            int water = (int) (waterAreas * Math.pow(random.nextDouble(), 2));
            int agrarian = (water + (random.nextInt(10) == 0 ? 1 : 0)) % 560;
            land.add(new PlantedArea(people.get(random.nextInt(farmers)), new UUID(1, agrarian % 25),
                    new UUID(2, agrarian), random.nextInt(3) == 0 ? null : new UUID(3, water), BigDecimal.TEN));
        }
        return land;
    }

    private static List<PlantedArea> randomLand(Random random) {
        int districts = random.nextInt(2, 5);
        List<UUID[]> cells = new ArrayList<>();
        int waterAreas = random.nextInt(0, 4);
        for (int d = 0; d < districts; d++) {
            int agrarianAreas = random.nextInt(1, 4);
            for (int a = 0; a < agrarianAreas; a++) {
                cells.add(new UUID[]{id(d), id(100 + 10 * d + a), null});
                for (int w = 0; w < waterAreas; w++) {
                    if (random.nextInt(3) == 0) { // A water area can serve several agrarian areas, or districts.
                        cells.add(new UUID[]{id(d), id(100 + 10 * d + a), id(200 + w)});
                    }
                }
            }
        }
        int people = random.nextInt(8, 27);
        List<UUID> farmers = IntStream.range(0, people).mapToObj(i -> id(300 + i)).toList();
        List<PlantedArea> land = new ArrayList<>();
        int crowded = random.nextInt(cells.size());
        for (UUID farmer : farmers) {
            int fields = random.nextInt(4) == 0 ? random.nextInt(2, 5) : 1;
            for (int f = 0; f < fields; f++) {
                UUID[] cell = cells.get(random.nextInt(3) == 0 ? crowded : random.nextInt(cells.size()));
                land.add(new PlantedArea(farmer, cell[0], cell[1], cell[2], BigDecimal.TEN));
            }
        }
        return land;
    }

    /** Whether some combination of the visible totals depends only on the land of one to four farmers. */
    private static boolean revealsSmallGroup(List<PlantedArea> land, Set<Area> visible) {
        List<List<Object>> cells = land.stream().map(VisibleAreasTest::cell).distinct().toList();
        List<UUID> farmers = land.stream().map(PlantedArea::farmerId).distinct().toList();
        List<Set<UUID>> farmersInCell = cells.stream().map(cell -> land.stream().filter(part -> cell(part).equals(cell))
                .map(PlantedArea::farmerId).collect(Collectors.toSet())).toList();
        long[][] totals = visible.stream().map(area -> cells.stream().mapToLong(cell -> land.stream()
                .anyMatch(part -> cell(part).equals(cell) && VisibleAreas.areasOf(part).contains(area)) ? 1 : 0)
                .toArray()).toArray(long[][]::new);
        int known = rank(totals, new BitSet());
        Set<BitSet> tried = new HashSet<>();
        int n = farmers.size();
        for (int a = 0; a < n; a++) {
            for (int b = a; b < n; b++) {
                for (int c = b; c < n; c++) {
                    for (int d = c; d < n; d++) {
                        Set<UUID> group = new HashSet<>(List.of(farmers.get(a)));
                        group.addAll(Set.copyOf(java.util.Arrays.asList(farmers.get(b), farmers.get(c), farmers.get(d))));
                        BitSet theirs = new BitSet();
                        for (int i = 0; i < cells.size(); i++) {
                            theirs.set(i, group.containsAll(farmersInCell.get(i)));
                        }
                        // Fewer independent totals without their cells: one of them was only about those cells.
                        if (!theirs.isEmpty() && tried.add(theirs) && rank(totals, theirs) < known) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    /** Gaussian elimination modulo a large prime, without the given columns. */
    private static int rank(long[][] matrix, BitSet without) {
        long prime = 2_147_483_647L;
        long[][] rows = java.util.Arrays.stream(matrix).map(long[]::clone).toArray(long[][]::new);
        int rank = 0;
        int columns = rows.length == 0 ? 0 : rows[0].length;
        for (int column = 0; column < columns && rank < rows.length; column++) {
            if (without.get(column)) {
                continue;
            }
            int pivot = rank;
            while (pivot < rows.length && rows[pivot][column] == 0) {
                pivot++;
            }
            if (pivot == rows.length) {
                continue;
            }
            long[] swap = rows[pivot];
            rows[pivot] = rows[rank];
            rows[rank] = swap;
            for (int row = rank + 1; row < rows.length; row++) {
                long factor = rows[row][column];
                for (int i = column; factor != 0 && i < columns; i++) {
                    rows[row][i] = Math.floorMod(rows[row][i] * swap[column] - swap[i] * factor, prime);
                }
            }
            rank++;
        }
        return rank;
    }

    private static List<Object> cell(PlantedArea part) {
        return java.util.Arrays.asList(part.agrarianAreaId(), part.waterAreaId());
    }

    private static Set<Area> allAreas(List<PlantedArea> land) {
        return land.stream().flatMap(part -> VisibleAreas.areasOf(part).stream()).collect(Collectors.toSet());
    }

    private static long farmersIn(List<PlantedArea> land, Area area) {
        return land.stream().filter(part -> VisibleAreas.areasOf(part).contains(area)).map(PlantedArea::farmerId)
                .distinct().count();
    }

    private static void plant(List<PlantedArea> land, int farmers, UUID district, UUID agrarianArea, UUID waterArea) {
        for (int i = 0; i < farmers; i++) {
            land.add(new PlantedArea(UUID.randomUUID(), district, agrarianArea, waterArea, BigDecimal.TEN));
        }
    }

    private static UUID id(int number) {
        return new UUID(0, number);
    }
}
