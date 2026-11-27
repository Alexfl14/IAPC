package com.example.demo.dto;

import java.util.List;

public class ChatResponse {
    private String query;
    private String answer;
    private List<String> sources;

    public ChatResponse() {}

    public ChatResponse(String query, String answer, List<String> sources) {
        this.query = query;
        this.answer = answer;
        this.sources = sources;
    }

    public String getQuery() { return query; }
    public void setQuery(String query) { this.query = query; }
    public String getAnswer() { return answer; }
    public void setAnswer(String answer) { this.answer = answer; }
    public List<String> getSources() { return sources; }
    public void setSources(List<String> sources) { this.sources = sources; }
}
