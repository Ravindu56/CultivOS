package com.cultivos.field.config;

import com.cultivos.field.common.ApiError;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Accepts tokens from the configured issuer. Spring Boot checks signature, issuer, expiry and audience. */
@Configuration
public class SecurityConfig {

    /** The CultivOS user ID. Never use the token's {@code sub}, which belongs to the identity provider. */
    public static final String USER_ID_CLAIM = "cultivos_id";

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, ObjectMapper json) throws Exception {
        AuthenticationEntryPoint unauthorised = (request, response, e) -> {
            response.setHeader("WWW-Authenticate", "Bearer");
            write(json, response, ApiError.of(401, "Sign in again"));
        };
        return http
                .csrf(AbstractHttpConfigurer::disable) // tokens only, no cookies
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers("/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/fields").hasRole("FARMER")
                        .requestMatchers(HttpMethod.POST, "/api/v1/fields").hasRole("FARMER")
                        .anyRequest().authenticated())
                .oauth2ResourceServer(server -> server
                        .authenticationEntryPoint(unauthorised)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(rolesFromToken())))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(unauthorised)
                        .accessDeniedHandler((request, response, e) ->
                                write(json, response, ApiError.of(403, "Not allowed for this account"))))
                .build();
    }

    /** Spring Boot adds this to its own token checks. A token without a usable user ID gets a 401. */
    @Bean
    OAuth2TokenValidator<Jwt> userIdValidator() {
        return token -> {
            try {
                UUID.fromString(token.getClaimAsString(USER_ID_CLAIM));
                return OAuth2TokenValidatorResult.success();
            } catch (IllegalArgumentException | NullPointerException e) {
                return OAuth2TokenValidatorResult.failure(
                        new OAuth2Error("invalid_token", "The token has no valid " + USER_ID_CLAIM, null));
            }
        };
    }

    private static JwtAuthenticationConverter rolesFromToken() {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        return converter;
    }

    private static void write(ObjectMapper json, HttpServletResponse response, ApiError error) throws IOException {
        response.setStatus(error.status());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        json.writeValue(response.getWriter(), error);
    }
}
