package com.example.demo.rag.config.service;

import com.example.demo.rag.config.data.RagConfigData;
import com.example.demo.rag.config.exception.RagException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Story 4, Task 1: reranker. The local Ollama chat model rates each candidate passage from 0 to 10 for the
 * question, and the candidates are sorted by that score (ties keep the vector-search order).
 * The model is the pinned chat model from .env (OLLAMA_CHAT_MODEL, a full tag such as llama3.2:3b).
 * If anything fails, the original order is kept.
 */
@Service
public class RerankerService {
    private static final Logger log = LoggerFactory.getLogger(RerankerService.class);
    private static final Pattern NUMBER = Pattern.compile("\\d+(?:\\.\\d+)?");

    private static final String SYSTEM = """
            You are a relevance judge for a search system.
            You get a QUESTION and a PASSAGE. Rate how useful the passage is for answering the question,
            from 0 (unrelated) to 10 (directly answers it).
            Reply with ONLY the number, nothing else.
            """;

    private final BiFunction<String, String, String> llm;
    private final RagConfigData config;
    private final String model;

    @Autowired
    public RerankerService(@Qualifier("generalChatClient") ChatClient chatClient,
                           RagConfigData config,
                           @Value("${spring.ai.ollama.chat.options.model}") String model) {
        this((system, user) -> chatClient.prompt().system(system).user(user).call().content(), config, model);
    }

    /** For tests: the model call is a plain function. */
    public RerankerService(BiFunction<String, String, String> llm, RagConfigData config, String model) {
        this.llm = llm;
        this.config = config;
        this.model = model;
    }

    public String modelName() {
        return model;
    }

    /** Reorders the candidates by relevance and keeps the best topK. On any failure: the first topK in the original order. */
    public List<Document> rerank(String query, List<Document> candidates, int topK) {
        if (candidates.size() <= 1) {
            return candidates;
        }
        long start = System.currentTimeMillis();
        try {
            List<Scored> scored = new ArrayList<>(candidates.size());
            for (int i = 0; i < candidates.size(); i++) {
                scored.add(new Scored(candidates.get(i), score(query, candidates.get(i)), i));
            }
            scored.sort((a, b) -> {
                int byScore = Double.compare(b.score, a.score);
                return byScore != 0 ? byScore : Integer.compare(a.position, b.position);
            });
            List<Document> result = scored.stream().limit(topK).map(s -> s.doc).toList();
            log.info("Reranked {} candidates to {} with {} in {} ms.", candidates.size(), result.size(), model,
                    System.currentTimeMillis() - start);
            return result;
        } catch (Exception e) {
            log.warn("Reranker failed ({}). Keeping the original order.", e.getMessage());
            return candidates.stream().limit(topK).toList();
        }
    }

    private double score(String query, Document doc) {
        String text = doc.getText() == null ? "" : doc.getText();
        int max = config.getRerank().getMaxPassageChars();
        if (text.length() > max) {
            text = text.substring(0, max);
        }
        String answer = llm.apply(SYSTEM, "QUESTION: " + query + "\n\nPASSAGE:\n" + text);
        if (answer == null) {
            throw new RagException("The reranker model returned no answer.");
        }
        Matcher m = NUMBER.matcher(answer);
        if (!m.find()) {
            return 0; // an unreadable answer for one passage just ranks it last
        }
        return Math.max(0, Math.min(10, Double.parseDouble(m.group())));
    }

    private record Scored(Document doc, double score, int position) {}
}
