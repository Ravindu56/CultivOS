package com.cultivos.cultivation.common;

/** The request does not match what is already saved. Becomes a 409. */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
