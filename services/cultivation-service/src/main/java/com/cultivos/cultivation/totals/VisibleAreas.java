package com.cultivos.cultivation.totals;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.IntStream;

/**
 * Chooses which areas can show a total without revealing a group of one to four farmers, even to someone who
 * adds and subtracts any of the visible totals.
 *
 * <p>Land is split into cells: the part of one agrarian area that uses one water area, or none. Every total is
 * a sum of cells. The cells form a graph. Each cell is an edge between its agrarian area and its water area,
 * and areas that cannot be told apart share a node:
 * <ul>
 *   <li>a visible agrarian area or water area has its own node;</li>
 *   <li>the hidden agrarian areas of a visible district share one, and so do those of all hidden districts;</li>
 *   <li>hidden water areas, and cells without one, are at node 0.</li>
 * </ul>
 * Whatever can be worked out from the visible totals is about the cells of some cut of this graph, that is, the
 * edges between two sets of nodes, and every cut can be worked out. So no small group is revealed exactly when
 * every cut that is not empty has at least five farmers.
 *
 * <p>Showing one more area splits one node in two. The only new cuts are those between the two parts, so only
 * those are checked.
 */
final class VisibleAreas {

    static final int MIN_FARMERS = 5;
    private static final int MAX_HIDDEN_GROUP = MIN_FARMERS - 1;
    private static final int HIDDEN = 0;

    /** Land in one agrarian area and one water area, with the farmers who plan to use it, sorted. */
    private record Cell(Place agrarianArea, Place waterArea, int[] farmers) {
    }

    /** An agrarian area or a water area. The place without a water area always stays at node 0. */
    private static final class Place {
        private final List<Cell> cells = new ArrayList<>();
        private int node = HIDDEN;
    }

    private record Candidate(Area area, int farmers, List<Place> places) {
    }

    private final List<Set<Place>> nodes = new ArrayList<>();
    private int[] reached = new int[16];
    private int search;

    private VisibleAreas() {
    }

    static Set<Area> choose(Collection<PlantedArea> land) {
        return new VisibleAreas().chooseFrom(land);
    }

    private Set<Area> chooseFrom(Collection<PlantedArea> land) {
        Set<Area> visible = new HashSet<>();
        for (Candidate candidate : candidates(land)) {
            if (candidate.farmers() >= MIN_FARMERS && show(candidate.places())) {
                visible.add(candidate.area());
            }
        }
        return visible;
    }

    /** Country, districts, agrarian areas, then water areas. The largest come first within each type. */
    private List<Candidate> candidates(Collection<PlantedArea> land) {
        record CellKey(UUID agrarianAreaId, UUID waterAreaId) {
        }
        Map<UUID, Integer> farmerNumbers = new HashMap<>();
        Map<CellKey, Set<Integer>> cells = new HashMap<>();
        Map<Area, Set<Integer>> farmers = new HashMap<>();
        Map<UUID, Set<UUID>> districts = new HashMap<>();
        for (PlantedArea part : land) {
            int farmer = farmerNumbers.computeIfAbsent(part.farmerId(), id -> farmerNumbers.size());
            cells.computeIfAbsent(new CellKey(part.agrarianAreaId(), part.waterAreaId()), key -> new TreeSet<>())
                    .add(farmer);
            districts.computeIfAbsent(part.districtId(), id -> new HashSet<>()).add(part.agrarianAreaId());
            for (Area area : areasOf(part)) {
                farmers.computeIfAbsent(area, key -> new HashSet<>()).add(farmer);
            }
        }

        Map<UUID, Place> agrarianAreas = new HashMap<>();
        Map<UUID, Place> waterAreas = new HashMap<>();
        cells.forEach((key, cellFarmers) -> {
            Place agrarianArea = agrarianAreas.computeIfAbsent(key.agrarianAreaId(), id -> new Place());
            Place waterArea = waterAreas.computeIfAbsent(key.waterAreaId(), id -> new Place());
            Cell cell = new Cell(agrarianArea, waterArea, cellFarmers.stream().mapToInt(Integer::intValue).toArray());
            agrarianArea.cells.add(cell);
            waterArea.cells.add(cell);
        });
        Set<Place> all = new LinkedHashSet<>(agrarianAreas.values());
        all.addAll(waterAreas.values());
        nodes.add(all);

        return farmers.entrySet().stream()
                .map(entry -> new Candidate(entry.getKey(), entry.getValue().size(), switch (entry.getKey().type()) {
                    case COUNTRY -> List.copyOf(agrarianAreas.values());
                    case DISTRICT -> districts.get(entry.getKey().id()).stream().map(agrarianAreas::get).toList();
                    case AGRARIAN_AREA -> List.of(agrarianAreas.get(entry.getKey().id()));
                    case WATER_AREA -> List.of(waterAreas.get(entry.getKey().id()));
                }))
                .sorted(Comparator.comparing((Candidate candidate) -> candidate.area().type())
                        .thenComparing(Candidate::farmers, Comparator.reverseOrder())
                        .thenComparing(candidate -> String.valueOf(candidate.area().id())))
                .toList();
    }

    static List<Area> areasOf(PlantedArea part) {
        List<Area> areas = new ArrayList<>(List.of(Area.COUNTRY, new Area(Area.Type.DISTRICT, part.districtId()),
                new Area(Area.Type.AGRARIAN_AREA, part.agrarianAreaId())));
        if (part.waterAreaId() != null) {
            areas.add(new Area(Area.Type.WATER_AREA, part.waterAreaId()));
        }
        return areas;
    }

    /** Moves the places to a node of their own, unless that would reveal a small group. */
    private boolean show(List<Place> places) {
        int from = places.getFirst().node;
        int to = nodes.size();
        nodes.add(new LinkedHashSet<>());
        move(places, to);
        // Without any path there is nothing between the two parts, so nothing new can be worked out.
        boolean safe = findPath(to, from, new int[0]) == null || !canSeparate(to, from, new int[0], new HashSet<>());
        if (!safe) {
            move(places, from);
            nodes.removeLast();
        }
        return safe;
    }

    private void move(List<Place> places, int to) {
        for (Place place : places) {
            nodes.get(place.node).remove(place);
            nodes.get(to).add(place);
            place.node = to;
        }
    }

    /**
     * Whether leaving out at most four farmers, including those already left out, cuts every path. Each path
     * must lose at least one cell, so it is enough to try the cells of any one path.
     */
    private boolean canSeparate(int from, int to, int[] leftOut, Set<List<Integer>> tried) {
        if (!tried.add(Arrays.stream(leftOut).boxed().toList())) {
            return false;
        }
        List<Cell> path = findPath(from, to, leftOut);
        if (path == null) {
            return true;
        }
        for (Cell cell : path) {
            if (cell.farmers().length <= MAX_HIDDEN_GROUP) {
                int[] more = union(leftOut, cell.farmers());
                if (more.length <= MAX_HIDDEN_GROUP && canSeparate(from, to, more, tried)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** A shortest path that uses only cells with other farmers than those left out, or null. */
    private List<Cell> findPath(int from, int to, int[] leftOut) {
        record Step(int node, Cell cell, Step previous) {
        }
        if (reached.length < nodes.size()) {
            reached = Arrays.copyOf(reached, nodes.size() * 2);
        }
        search++;
        reached[from] = search;
        ArrayDeque<Step> open = new ArrayDeque<>(List.of(new Step(from, null, null)));
        while (!open.isEmpty()) {
            Step step = open.remove();
            for (Place place : nodes.get(step.node())) {
                for (Cell cell : place.cells) {
                    int next = place == cell.agrarianArea() ? cell.waterArea().node : cell.agrarianArea().node;
                    if (reached[next] == search || isSubset(cell.farmers(), leftOut)) {
                        continue;
                    }
                    reached[next] = search;
                    Step reachedStep = new Step(next, cell, step);
                    if (next == to) {
                        List<Cell> path = new ArrayList<>();
                        for (Step back = reachedStep; back.cell() != null; back = back.previous()) {
                            path.add(back.cell());
                        }
                        return path;
                    }
                    open.add(reachedStep);
                }
            }
        }
        return null;
    }

    private static boolean isSubset(int[] farmers, int[] of) {
        if (farmers.length > of.length) {
            return false;
        }
        for (int farmer : farmers) {
            if (Arrays.binarySearch(of, farmer) < 0) {
                return false;
            }
        }
        return true;
    }

    private static int[] union(int[] a, int[] b) {
        return IntStream.concat(Arrays.stream(a), Arrays.stream(b)).sorted().distinct().toArray();
    }
}
