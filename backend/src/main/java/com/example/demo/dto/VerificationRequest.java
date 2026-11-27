package com.example.demo.dto;

public class VerificationRequest {
    private String claim;

    public VerificationRequest() {}

    public VerificationRequest(String claim) {
        this.claim = claim;
    }

    public String getClaim() {
        return claim;
    }

    public void setClaim(String claim) {
        this.claim = claim;
    }
}
