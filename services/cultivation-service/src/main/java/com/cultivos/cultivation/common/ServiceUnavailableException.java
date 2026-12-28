package com.cultivos.cultivation.common;

/** Another service that is needed for the answer did not reply properly. Becomes a 503. */
public class ServiceUnavailableException extends RuntimeException {

    public ServiceUnavailableException(String message) {
        super(message);
    }
}
