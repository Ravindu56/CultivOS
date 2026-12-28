package com.cultivos.cultivation.totals;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Instant;

/**
 * Checks every minute whether the daily run is due. Unlike a fixed time, this also catches up after the service
 * was off at 02:00 and tries again after a failure.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "totals.scheduled", matchIfMissing = true)
class TotalsJob {

    private final TotalsService totals;

    TotalsJob(TotalsService totals) {
        this.totals = totals;
    }

    @Scheduled(fixedDelayString = "1m")
    void runIfDue() {
        totals.runIfDue(Instant.now());
    }
}
