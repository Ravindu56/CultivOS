package com.cultivos.cultivation.planning;

import com.cultivos.cultivation.config.SecurityConfig;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/planting-plans")
class PlantingPlanController {

    private final PlantingPlanService plans;

    PlantingPlanController(PlantingPlanService plans) {
        this.plans = plans;
    }

    @GetMapping
    List<PlantingPlan> list(@AuthenticationPrincipal Jwt token, @RequestParam Season season,
                            @RequestParam int seasonYear) {
        return plans.list(SecurityConfig.userId(token), season, seasonYear);
    }

    @PutMapping("/{planId}")
    ResponseEntity<PlantingPlan> save(@AuthenticationPrincipal Jwt token, @PathVariable UUID planId,
                                      @Valid @RequestBody PlantingPlan.Input plan) {
        PlantingPlanService.Saved saved =
                plans.save(SecurityConfig.userId(token), planId, plan, token.getTokenValue());
        return ResponseEntity.status(saved.created() ? 201 : 200).body(saved.plan());
    }

    @DeleteMapping("/{planId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void withdraw(@AuthenticationPrincipal Jwt token, @PathVariable UUID planId) {
        plans.withdraw(SecurityConfig.userId(token), planId);
    }
}
