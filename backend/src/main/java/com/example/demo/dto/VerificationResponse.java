package com.example.demo.dto;

import java.util.List;

public class VerificationResponse {
    private String claim;
    private String verdict;
    private String confidence;
    private String explanation;
    private List<String> sources;
    private int retrievedPassagesCount;
    private String rawAnalysis;

    public VerificationResponse() {}

    public VerificationResponse(String claim, String verdict, String confidence,
                                String explanation, List<String> sources,
                                int retrievedPassagesCount, String rawAnalysis) {
        this.claim = claim;
        this.verdict = verdict;
        this.confidence = confidence;
        this.explanation = explanation;
        this.sources = sources;
        this.retrievedPassagesCount = retrievedPassagesCount;
        this.rawAnalysis = rawAnalysis;
    }

    public String getClaim() { return claim; }
    public void setClaim(String claim) { this.claim = claim; }

    public String getVerdict() { return verdict; }
    public void setVerdict(String verdict) { this.verdict = verdict; }

    public String getConfidence() { return confidence; }
    public void setConfidence(String confidence) { this.confidence = confidence; }

    public String getExplanation() { return explanation; }
    public void setExplanation(String explanation) { this.explanation = explanation; }

    public List<String> getSources() { return sources; }
    public void setSources(List<String> sources) { this.sources = sources; }

    public int getRetrievedPassagesCount() { return retrievedPassagesCount; }
    public void setRetrievedPassagesCount(int retrievedPassagesCount) { this.retrievedPassagesCount = retrievedPassagesCount; }

    public String getRawAnalysis() { return rawAnalysis; }
    public void setRawAnalysis(String rawAnalysis) { this.rawAnalysis = rawAnalysis; }
}
