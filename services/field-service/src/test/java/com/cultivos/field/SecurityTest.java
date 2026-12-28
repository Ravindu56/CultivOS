package com.cultivos.field;

import com.nimbusds.jwt.JWTClaimsSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.MediaType;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Named.named;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SecurityTest extends ApiTest {

    static Stream<Arguments> badTokens() {
        return Stream.of(
                bad("expired", claims -> claims.expirationTime(Date.from(Instant.now().minusSeconds(120)))),
                bad("other issuer", claims -> claims.issuer("http://other.test")),
                bad("other audience", claims -> claims.audience("other")),
                bad("no audience", claims -> claims.audience((String) null)),
                bad("no user ID", claims -> claims.claim("cultivos_id", null)),
                bad("user ID is not a UUID", claims -> claims.claim("cultivos_id", "7")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("badTokens")
    void refusesABadToken(Consumer<JWTClaimsSet.Builder> changes) throws Exception {
        call(TestIssuer.token(farmer, changes), get("/api/v1/fields")).andExpect(status().isUnauthorized());
    }

    @Test
    void refusesMissingForgedAndUnreadableTokens() throws Exception {
        call(null, get("/api/v1/fields")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401)).andExpect(jsonPath("$.errors").isEmpty());
        call(null, get("/api/v1/areas?type=DISTRICT")).andExpect(status().isUnauthorized());
        call(TestIssuer.signedByStranger(farmer), get("/api/v1/fields")).andExpect(status().isUnauthorized());
        call("nonsense", get("/api/v1/fields")).andExpect(status().isUnauthorized());
    }

    @Test
    void onlyFarmersHaveFieldsButEveryoneCanReadAreas() throws Exception {
        String trader = TestIssuer.token(farmer, claims -> claims.claim("roles", List.of("TRADER")));
        String noRole = TestIssuer.token(farmer, claims -> claims.claim("roles", null));

        for (String token : List.of(trader, noRole)) {
            call(token, get("/api/v1/fields")).andExpect(status().isForbidden());
            call(token, post("/api/v1/fields").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsBytes(newField()))).andExpect(status().isForbidden());
            call(token, get("/api/v1/fields/" + UUID.randomUUID())).andExpect(status().isNotFound());
            call(token, get("/api/v1/areas?type=DISTRICT")).andExpect(status().isOk());
        }
    }

    @Test
    void healthIsPublicAndNothingElseIsExposed() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
        mvc.perform(get("/actuator/env")).andExpect(status().isUnauthorized());
    }

    @Test
    void everyErrorHasTheSharedShape() throws Exception {
        String token = "Bearer " + TestIssuer.farmer(farmer);
        mvc.perform(get("/api/v1/unknown").header("Authorization", token)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404)).andExpect(jsonPath("$.errors").isArray());
        mvc.perform(delete("/api/v1/areas").header("Authorization", token)).andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405));
        mvc.perform(post("/api/v1/fields").header("Authorization", token).contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType()).andExpect(jsonPath("$.status").value(415));
        for (String broken : List.of("", "{", "[]", "null")) {
            mvc.perform(post("/api/v1/fields").header("Authorization", token)
                            .contentType(MediaType.APPLICATION_JSON).content(broken))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.status").value(400));
        }
        mvc.perform(post("/api/v1/fields").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.length()").value(8));
    }

    private static Arguments bad(String name, Consumer<JWTClaimsSet.Builder> changes) {
        return Arguments.of(named(name, changes));
    }
}
