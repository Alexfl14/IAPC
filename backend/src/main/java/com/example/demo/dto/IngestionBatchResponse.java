package com.example.demo.dto;

import java.util.List;

public record IngestionBatchResponse(int total, int succeeded, int failed, List<SourceResult> results) {}
