package com.cultivos.cultivation.planning;

import com.cultivos.cultivation.common.NotFoundException;
import com.cultivos.cultivation.common.ServiceUnavailableException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.net.ConnectException;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.time.Duration;
import java.util.UUID;

/** Reads a field from field-service with the farmer's own token, so field-service checks who owns it. */
@Component
class FieldClient {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(1);
    private static final Duration RESPONSE_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration RETRY_AFTER = Duration.ofMillis(200);

    private record Answer(UUID id, BigDecimal areaSquareMetres, UUID districtId, UUID agrarianAreaId,
                          UUID waterAreaId, Integer version) {

        boolean isComplete() {
            return id != null && areaSquareMetres != null && districtId != null && agrarianAreaId != null
                    && version != null;
        }
    }

    private final RestClient http;

    FieldClient(RestClient.Builder builder, @Value("${field-service.url}") String url) {
        var requests = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1).connectTimeout(CONNECT_TIMEOUT).build());
        requests.setReadTimeout(RESPONSE_TIMEOUT);
        this.http = builder.baseUrl(url).requestFactory(requests).build();
    }

    /** Throws {@link NotFoundException} when the field is missing or belongs to someone else. */
    FieldCopy get(UUID ownerId, UUID fieldId, String token) {
        try {
            return read(ownerId, fieldId, token);
        } catch (HttpServerErrorException.ServiceUnavailable | ResourceAccessException e) {
            if (e instanceof ResourceAccessException && !isConnectionFailure(e)) {
                throw unavailable(e); // It may only be slow, and trying again would make it slower.
            }
        }
        try {
            Thread.sleep(RETRY_AFTER);
            return read(ownerId, fieldId, token);
        } catch (HttpServerErrorException.ServiceUnavailable | ResourceAccessException e) {
            throw unavailable(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable(e);
        }
    }

    private FieldCopy read(UUID ownerId, UUID fieldId, String token) {
        Answer field;
        try {
            field = http.get().uri("/api/v1/fields/{id}", fieldId)
                    .headers(headers -> headers.setBearerAuth(token))
                    .retrieve().body(Answer.class);
        } catch (HttpClientErrorException.NotFound e) {
            throw new NotFoundException();
        } catch (HttpServerErrorException.ServiceUnavailable | ResourceAccessException e) {
            throw e;
        } catch (RestClientException e) {
            throw unavailable(e);
        }
        if (field == null || !field.isComplete() || !field.id().equals(fieldId)) {
            throw new ServiceUnavailableException("field-service sent an incomplete field");
        }
        return new FieldCopy(fieldId, ownerId, field.areaSquareMetres(), field.districtId(), field.agrarianAreaId(),
                field.waterAreaId(), field.version());
    }

    private static boolean isConnectionFailure(Exception e) {
        return e.getCause() instanceof ConnectException || e.getCause() instanceof HttpConnectTimeoutException;
    }

    /** Names only the kind of failure, because an answer can contain the farmer's details. */
    private static ServiceUnavailableException unavailable(Exception e) {
        String reason = e instanceof HttpClientErrorException answer ? answer.getStatusCode().toString()
                : (e.getCause() == null ? e : e.getCause()).getClass().getSimpleName();
        return new ServiceUnavailableException("field-service: " + reason);
    }
}
