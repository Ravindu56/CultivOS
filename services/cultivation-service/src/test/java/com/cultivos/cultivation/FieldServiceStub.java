package com.cultivos.cultivation;

import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** Answers like field-service over real HTTP: only the owner in the token gets the field. */
final class FieldServiceStub {

    record StubField(UUID owner, double area, int version) {
    }

    static final Map<UUID, StubField> FIELDS = new ConcurrentHashMap<>();
    static final AtomicInteger REQUESTS = new AtomicInteger();
    /** The next answers that fail with {@link #failStatus}. */
    static final AtomicInteger FAILURES = new AtomicInteger();
    static volatile int failStatus = 503;
    static volatile String brokenAnswer;
    static volatile long delayMillis;

    private static HttpServer server = start(0);
    private static final int PORT = server.getAddress().getPort();

    private FieldServiceStub() {
    }

    static String url() {
        return "http://localhost:" + PORT;
    }

    static void reset() {
        REQUESTS.set(0);
        FAILURES.set(0);
        failStatus = 503;
        brokenAnswer = null;
        delayMillis = 0;
    }

    static void stop() {
        server.stop(0);
    }

    static void startAgain() {
        server = start(PORT);
    }

    private static HttpServer start(int port) {
        try {
            HttpServer started = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
            started.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            started.createContext("/api/v1/fields/", FieldServiceStub::answer);
            started.start();
            return started;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void answer(HttpExchange exchange) throws IOException {
        REQUESTS.incrementAndGet();
        try {
            Thread.sleep(delayMillis);
            if (FAILURES.getAndUpdate(left -> Math.max(0, left - 1)) > 0) {
                send(exchange, failStatus, "{}");
                return;
            }
            if (brokenAnswer != null) {
                send(exchange, 200, brokenAnswer);
                return;
            }
            String token = exchange.getRequestHeaders().getFirst("Authorization").substring("Bearer ".length());
            UUID user = UUID.fromString(SignedJWT.parse(token).getJWTClaimsSet().getStringClaim("cultivos_id"));
            UUID id = UUID.fromString(exchange.getRequestURI().getPath().replaceFirst(".*/", ""));
            StubField field = FIELDS.get(id);
            if (field == null || !field.owner().equals(user)) {
                send(exchange, 404, "{\"status\":404}");
                return;
            }
            send(exchange, 200, """
                    {"id":"%s","name":"Not needed","areaSquareMetres":%s,"version":%d,"boundary":{"type":"Polygon"},
                     "districtId":"%s","agrarianAreaId":"%s"}""".formatted(id, field.area(), field.version(),
                    ApiTest.DISTRICT, ApiTest.AGRARIAN_AREA));
        } catch (Exception e) {
            send(exchange, 500, e.toString());
        }
    }

    private static void send(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
