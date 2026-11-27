package com.example.demo.controller;

import com.example.demo.rag.config.exception.InvalidFilterException;
import com.example.demo.rag.config.exception.RagException;
import com.example.demo.rag.config.service.SearchFilter;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.LinkedHashMap;
import java.util.Map;

/** Turns application failures into a logged, readable JSON error instead of an opaque 500 page. */
@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(RagException.class)
    public ResponseEntity<Map<String, String>> onRagException(RagException e) {
        log.error("Request failed: {}", e.getMessage(), e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("error", String.valueOf(e.getMessage())));
    }

    /** Invalid filter: 400 with the list of valid fields and operators. */
    @ExceptionHandler(InvalidFilterException.class)
    public ResponseEntity<Map<String, Object>> onInvalidFilter(InvalidFilterException e) {
        log.warn("Rejected filter: {}", e.getMessage());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", e.getMessage());
        body.put("validFields", SearchFilter.validFields());
        body.put("syntax", "filter=field:operator:value (repeat for several), logic=and|or, 'in' takes comma-separated values");
        return ResponseEntity.badRequest().body(body);
    }
}
