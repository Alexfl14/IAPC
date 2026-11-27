package com.example.demo.dto;

import java.util.List;

public record SearchResponse(String query, boolean filtered, boolean reranked, int count, List<SearchHit> hits) {}
