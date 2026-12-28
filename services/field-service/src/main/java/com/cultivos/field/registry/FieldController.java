package com.cultivos.field.registry;

import com.cultivos.field.config.SecurityConfig;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/fields")
class FieldController {

    private final FieldService fields;

    FieldController(FieldService fields) {
        this.fields = fields;
    }

    @GetMapping
    FieldService.Page list(@AuthenticationPrincipal Jwt token,
                           @RequestParam(defaultValue = "0") @Min(value = 0, message = "Use 0 or more") int page,
                           @RequestParam(defaultValue = "20") @Min(value = 1, message = "Use 1 to 100")
                           @Max(value = 100, message = "Use 1 to 100") int size) {
        return fields.list(userId(token), page, size);
    }

    @PostMapping
    ResponseEntity<Field> create(@AuthenticationPrincipal Jwt token,
                                 @Valid @RequestBody FieldRequests.Create request) {
        FieldService.Saved saved = fields.create(userId(token), request.id, request.details);
        return ResponseEntity.status(saved.created() ? 201 : 200).body(saved.field());
    }

    @GetMapping("/{fieldId}")
    Field get(@AuthenticationPrincipal Jwt token, @PathVariable UUID fieldId) {
        return fields.get(userId(token), fieldId);
    }

    @PutMapping("/{fieldId}")
    Field update(@AuthenticationPrincipal Jwt token, @PathVariable UUID fieldId,
                 @Valid @RequestBody FieldRequests.Update request) {
        return fields.update(userId(token), fieldId, request.version, request.details);
    }

    @DeleteMapping("/{fieldId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal Jwt token, @PathVariable UUID fieldId) {
        fields.delete(userId(token), fieldId);
    }

    @PostMapping("/{fieldId}/soil-records")
    @ResponseStatus(HttpStatus.CREATED)
    SoilRecord addSoilRecord(@AuthenticationPrincipal Jwt token, @PathVariable UUID fieldId,
                             @Valid @RequestBody SoilDetails soil) {
        return fields.addSoilRecord(userId(token), fieldId, soil);
    }

    private static UUID userId(Jwt token) {
        return UUID.fromString(token.getClaimAsString(SecurityConfig.USER_ID_CLAIM));
    }
}
