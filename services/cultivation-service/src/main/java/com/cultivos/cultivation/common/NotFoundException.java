package com.cultivos.cultivation.common;

/** The item is missing or belongs to someone else. The response never says which. */
public class NotFoundException extends RuntimeException {

    public NotFoundException() {
        super("Not found");
    }
}
