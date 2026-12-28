package com.cultivos.cultivation;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** Signs tokens and serves its public key over HTTP, so tests use the real token checks. */
final class TestIssuer {

    static final String ISSUER = "http://issuer.test";
    private static final RSAKey KEY = newKey();
    private static final HttpServer SERVER = start();

    private TestIssuer() {
    }

    static String keysUrl() {
        return "http://localhost:" + SERVER.getAddress().getPort() + "/jwks";
    }

    static String farmer(UUID userId) {
        return token(userId, claims -> { });
    }

    static String token(UUID userId, Consumer<JWTClaimsSet.Builder> changes) {
        return sign(KEY, userId, changes);
    }

    static String signedByStranger(UUID userId) {
        return sign(newKey(), userId, claims -> { });
    }

    private static String sign(RSAKey key, UUID userId, Consumer<JWTClaimsSet.Builder> changes) {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .issuer(ISSUER).audience("cultivos-api").subject("provider-id")
                .claim("cultivos_id", userId.toString()).claim("roles", List.of("FARMER"))
                .issueTime(new Date()).expirationTime(Date.from(Instant.now().plusSeconds(300)));
        changes.accept(claims);
        SignedJWT jwt = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY.getKeyID()).build(), claims.build());
        try {
            jwt.sign(new RSASSASigner(key));
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
        return jwt.serialize();
    }

    private static RSAKey newKey() {
        try {
            return new RSAKeyGenerator(2048).keyID(UUID.randomUUID().toString()).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            byte[] keys = new JWKSet(KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
            server.createContext("/jwks", exchange -> {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, keys.length);
                exchange.getResponseBody().write(keys);
                exchange.close();
            });
            server.start();
            return server;
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
