package com.cultivos.cultivation.planning;

import com.cultivos.cultivation.config.SecurityConfig;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/crop-history/{fieldId}")
class CropHistoryController {

    private final CropHistoryService history;

    CropHistoryController(CropHistoryService history) {
        this.history = history;
    }

    @GetMapping
    List<PastSeason> get(@AuthenticationPrincipal Jwt token, @PathVariable UUID fieldId) {
        return history.get(SecurityConfig.userId(token), fieldId, token.getTokenValue());
    }

    @PutMapping
    List<PastSeason> replace(@AuthenticationPrincipal Jwt token, @PathVariable UUID fieldId,
                             @RequestBody @Size(max = 10, message = "Enter at most 10 seasons")
                             List<@NotNull(message = "Enter a season") @Valid PastSeason> seasons) {
        return history.replace(SecurityConfig.userId(token), fieldId, seasons, token.getTokenValue());
    }
}
