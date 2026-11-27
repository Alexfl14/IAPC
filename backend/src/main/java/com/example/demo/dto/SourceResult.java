package com.example.demo.dto;

/** Result for one internet source. status is OK or FAILED; message explains it. */
public record SourceResult(String type, String url, String status, String message, int documents, int chunks) {}
