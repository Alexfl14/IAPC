package com.example.demo.rag.config.exception;

/** A metadata filter in the URL is malformed or uses a field/operator that is not whitelisted (answered as HTTP 400). */
public class InvalidFilterException extends RuntimeException {

    public InvalidFilterException(String message) {
        super(message);
    }
}
