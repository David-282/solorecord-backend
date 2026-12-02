package com.solorecord.solorecord_backend.outbreak.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestControllerAdvice
public class OutbreakExceptionHandler {

    @ExceptionHandler(AlertNotFoundException.class)
    public ResponseEntity<Map<String, String>> handleNotFound(AlertNotFoundException ex) {
        return body(HttpStatus.NOT_FOUND, ex);
    }

    @ExceptionHandler(InvalidAlertStateException.class)
    public ResponseEntity<Map<String, String>> handleConflict(InvalidAlertStateException ex) {
        return body(HttpStatus.CONFLICT, ex);
    }

    @ExceptionHandler(InvalidRuleException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(InvalidRuleException ex) {
        return body(HttpStatus.BAD_REQUEST, ex);
    }

    private static ResponseEntity<Map<String, String>> body(HttpStatus status, RuntimeException ex) {
        return ResponseEntity.status(status).body(Map.of("message", ex.getMessage()));
    }
}
