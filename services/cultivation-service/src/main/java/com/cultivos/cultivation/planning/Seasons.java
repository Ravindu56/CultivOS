package com.cultivos.cultivation.planning;

import java.time.LocalDate;
import java.time.ZoneId;

final class Seasons {

    private static final ZoneId SRI_LANKA = ZoneId.of("Asia/Colombo");

    private Seasons() {
    }

    static int currentYear() {
        return LocalDate.now(SRI_LANKA).getYear();
    }
}
