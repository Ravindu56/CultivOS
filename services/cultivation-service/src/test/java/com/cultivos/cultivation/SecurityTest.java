package com.cultivos.cultivation;

import com.nimbusds.jwt.JWTClaimsSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Named.named;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SecurityTest extends ApiTest {

    private static final String PLANS = "/api/v1/planting-plans?season=MAHA&seasonYear=2026";

    static Stream<Arguments> badTokens() {
        return Stream.of(
                bad("expired", claims -> claims.expirationTime(Date.from(Instant.now().minusSeconds(120)))),
                bad("other issuer", claims -> claims.issuer("http://other.test")),
                bad("other audience", claims -> claims.audience("other")),
                bad("no user ID", claims -> claims.claim("cultivos_id", null)),
                bad("user ID is not a UUID", claims -> claims.claim("cultivos_id", "7")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("badTokens")
    void refusesABadToken(Consumer<JWTClaimsSet.Builder> changes) throws Exception {
        call(TestIssuer.token(farmer, changes), get(PLANS)).andExpect(status().isUnauthorized());
    }

    @Test
    void refusesMissingAndForgedTokens() throws Exception {
        call(null, get(PLANS)).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.status").value(401));
        call(null, get("/api/v1/crop-history/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
        call(TestIssuer.signedByStranger(farmer), get(PLANS)).andExpect(status().isUnauthorized());
    }

    @Test
    void healthIsPublicAndNothingElseIsExposed() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
        mvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/unknown").header("Authorization", "Bearer " + TestIssuer.farmer(farmer)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.status").value(404));
    }

    private static Arguments bad(String name, Consumer<JWTClaimsSet.Builder> changes) {
        return Arguments.of(named(name, changes));
    }
}
