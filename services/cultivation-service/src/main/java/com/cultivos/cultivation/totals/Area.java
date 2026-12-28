package com.cultivos.cultivation.totals;

import java.util.UUID;

/** An area with totals. The country has no ID. */
record Area(Type type, UUID id) {

    /** In the order in which areas are considered for showing. */
    enum Type { COUNTRY, DISTRICT, AGRARIAN_AREA, WATER_AREA }

    static final Area COUNTRY = new Area(Type.COUNTRY, null);
}
