package com.cultivos.field.registry;

import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
class AreaController {

    private final AreaRepository areas;

    AreaController(AreaRepository areas) {
        this.areas = areas;
    }

    @GetMapping("/api/v1/areas")
    List<Area> list(@RequestParam AreaType type, @RequestParam(required = false) UUID parentId) {
        return areas.list(type, parentId, LocaleContextHolder.getLocale().getLanguage());
    }
}
