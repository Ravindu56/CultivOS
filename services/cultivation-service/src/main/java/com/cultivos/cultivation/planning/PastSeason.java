package com.cultivos.cultivation.planning;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/** What grew on a field in one season. The year is the one the season starts in. */
public record PastSeason(
        @NotNull(message = "Choose the season") Season season,
        @NotNull(message = "Enter the year") Integer seasonYear,
        @NotEmpty(message = "Choose at least one crop") List<@NotNull(message = "Choose a crop") PastCrop> crops) {

    public enum PastCrop {
        PADDY, MAIZE, GREEN_GRAM, COWPEA, GROUNDNUT, CHILLI, BIG_ONION, TOMATO, SESAME, OTHER, NOT_CULTIVATED
    }
}
