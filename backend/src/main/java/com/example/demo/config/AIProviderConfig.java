package com.example.demo.config;

import com.example.demo.rag.config.data.RagConfigData;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class AIProviderConfig {

    @Bean
    public TokenTextSplitter tokenTextSplitter(RagConfigData config) {
        var chunk = config.getChunk();
        return TokenTextSplitter.builder()
                .withChunkSize(chunk.getSize())
                .withMinChunkSizeChars(chunk.getMinChunkSize())
                .withMinChunkLengthToEmbed(chunk.getMinChunkToEmbed())
                .withMaxNumChunks(chunk.getMaxNumChunks())
                .withKeepSeparator(chunk.isKeepSeparator())
                .build();
    }

    /** The chat client used for claim verdicts and the free Q&A (see FakeNewsVerificationService). */
    @Bean({"generalChatClient", "ollamaGeneralChatClient"})
    public ChatClient generalChatClient(OllamaChatModel chatModel) {
        return ChatClient.builder(chatModel).build();
    }
}
