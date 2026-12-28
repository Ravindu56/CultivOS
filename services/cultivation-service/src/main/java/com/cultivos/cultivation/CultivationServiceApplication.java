package com.cultivos.cultivation;

import com.cultivos.cultivation.totals.TotalsService;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@SpringBootApplication
public class CultivationServiceApplication {

    /** For development: calculate the planting totals now, then stop. Works while the service is running. */
    static final String RUN_TOTALS = "run-totals";

    public static void main(String[] args) {
        if (List.of(args).contains(RUN_TOTALS)) {
            runTotals(args).close();
        } else {
            SpringApplication.run(CultivationServiceApplication.class, args);
        }
    }

    static ConfigurableApplicationContext runTotals(String... args) {
        SpringApplication application = new SpringApplication(CultivationServiceApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.setDefaultProperties(Map.of("totals.scheduled", false, "spring.kafka.listener.auto-startup", false));
        ConfigurableApplicationContext context = application.run(args);
        context.getBean(TotalsService.class).run(Instant.now());
        return context;
    }
}
