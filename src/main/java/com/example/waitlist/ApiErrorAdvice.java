package com.example.waitlist;

import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;
import java.util.Map;

@RestControllerAdvice
class ApiErrorAdvice {
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<Map<String, Object>> unsupportedContentType(HttpMediaTypeNotSupportedException ignored) {
        return ResponseEntity.badRequest().body(Map.of(
                "code", "INVALID_INPUT",
                "message", "Invalid request",
                "details", List.of("Content-Type must be application/json")));
    }
}
