package com.example.demo.dto;

/** One retrieved chunk with its metadata. */
public record SearchHit(String docId, Integer version, String source, String sourceUrl, Integer page,
                        Integer chunkIndex, Double score, String text) {}
