package com.example.demo.config;

import com.example.demo.rag.config.data.RagConfigData;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.rag.advisor.RetrievalAugmentationAdvisor;
import org.springframework.ai.rag.retrieval.search.VectorStoreDocumentRetriever;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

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

    @Bean
    public SimpleLoggerAdvisor simpleLoggerAdvisor() {
        return new SimpleLoggerAdvisor();
    }

    @Bean({"generalChatClient", "ollamaGeneralChatClient"})
    public ChatClient generalChatClient(OllamaChatModel chatModel) {
        return ChatClient.builder(chatModel).build();
    }

    @Bean
    public RetrievalAugmentationAdvisor retrievalAugmentationAdvisor(VectorStore vectorStore,
                                                              RagConfigData ragConfigData) {
        return RetrievalAugmentationAdvisor.builder()
                .documentRetriever(VectorStoreDocumentRetriever.builder()
                        .vectorStore(vectorStore)
                        .topK(ragConfigData.getTopK())
                        .similarityThreshold(ragConfigData.getSimilarityThreshold())
                        .build())
                .build();
    }

    @Bean({"ragChatClient", "ollamaAdvancedRAGChatClient", "openAIAdvancedRAGChatClient"})
    @Primary
    public ChatClient ragChatClient(OllamaChatModel chatModel,
                                    RetrievalAugmentationAdvisor retrievalAugmentationAdvisor,
                                    SimpleLoggerAdvisor simpleLoggerAdvisor) {
        return ChatClient.builder(chatModel)
                .defaultAdvisors(retrievalAugmentationAdvisor, simpleLoggerAdvisor)
                .build();
    }
}
