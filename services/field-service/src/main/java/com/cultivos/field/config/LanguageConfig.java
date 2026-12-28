package com.cultivos.field.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.LocaleResolver;
import org.springframework.web.servlet.i18n.AcceptHeaderLocaleResolver;

import java.util.List;
import java.util.Locale;

/** Uses the Accept-Language header, falling back to English for any other language. */
@Configuration
public class LanguageConfig {

    @Bean
    LocaleResolver localeResolver() {
        AcceptHeaderLocaleResolver resolver = new AcceptHeaderLocaleResolver();
        resolver.setSupportedLocales(List.of(Locale.ENGLISH, Locale.of("si"), Locale.of("ta")));
        resolver.setDefaultLocale(Locale.ENGLISH);
        return resolver;
    }
}
