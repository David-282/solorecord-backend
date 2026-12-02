package com.solorecord.solorecord_backend.outbreak.exception;

public class InvalidAlertStateException extends RuntimeException {
    public InvalidAlertStateException(String message) {
        super(message);
    }
}
