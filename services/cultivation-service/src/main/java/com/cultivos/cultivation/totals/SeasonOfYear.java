package com.cultivos.cultivation.totals;

import com.cultivos.cultivation.planning.Season;

import java.time.LocalDate;
import java.util.List;

/** A season and the year it starts in. Totals cover the current season and the next one. */
record SeasonOfYear(Season season, int year) {

    /** Yala is counted from April to August, and Maha from September to March. */
    static List<SeasonOfYear> currentAndNext(LocalDate date) {
        int year = date.getYear();
        int month = date.getMonthValue();
        if (month < 4) {
            return List.of(new SeasonOfYear(Season.MAHA, year - 1), new SeasonOfYear(Season.YALA, year));
        }
        if (month < 9) {
            return List.of(new SeasonOfYear(Season.YALA, year), new SeasonOfYear(Season.MAHA, year));
        }
        return List.of(new SeasonOfYear(Season.MAHA, year), new SeasonOfYear(Season.YALA, year + 1));
    }
}
