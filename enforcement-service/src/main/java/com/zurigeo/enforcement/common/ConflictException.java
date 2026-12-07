package com.zurigeo.enforcement.common;

/** The request is valid but clashes with current state (illegal transition, duplicate, …). */
public class ConflictException extends RuntimeException {
    public ConflictException(String message) {
        super(message);
    }
}
