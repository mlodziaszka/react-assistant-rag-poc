package com.example.langchain4j.ragpoc.rag;

import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.rag.content.retriever.ContentRetriever;
import dev.langchain4j.rag.content.retriever.EmbeddingStoreContentRetriever;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.store.embedding.EmbeddingStore;
import dev.langchain4j.store.embedding.qdrant.QdrantEmbeddingStore;
import io.qdrant.client.QdrantClient;
import io.qdrant.client.QdrantGrpcClient;
import io.qdrant.client.grpc.Collections.Distance;
import io.qdrant.client.grpc.Collections.VectorParams;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutionException;

/**
 * Wires the whole LangChain4j RAG pipeline explicitly.
 *
 * ChatModel (Anthropic) and EmbeddingModel (OpenAI) are autoconfigured beans
 * from the two starters, injected here by type.
 */
@Configuration
public class AssistantConfig {

    private static final Logger log = LoggerFactory.getLogger(AssistantConfig.class);

    /**
     * Qdrant-backed vector store.
     */
    @Bean
    public EmbeddingStore<TextSegment> embeddingStore(
            @Value("${app.qdrant.host}") String host,
            @Value("${app.qdrant.grpc-port}") int grpcPort,
            @Value("${app.qdrant.collection-name}") String collectionName,
            @Value("${app.qdrant.vector-size}") int vectorSize) throws ExecutionException, InterruptedException {

        try (QdrantClient client = new QdrantClient(QdrantGrpcClient.newBuilder(host, grpcPort, false).build())) {
            if (!client.collectionExistsAsync(collectionName).get()) {
                client.createCollectionAsync(collectionName,
                        VectorParams.newBuilder()
                                .setSize(vectorSize)
                                .setDistance(Distance.Cosine)
                                .build()).get();
                log.info("Created Qdrant collection '{}' (size={}, distance=Cosine)", collectionName, vectorSize);
            } else {
                log.info("Qdrant collection '{}' already exists", collectionName);
            }
        }

        return QdrantEmbeddingStore.builder()
                .host(host)
                .port(grpcPort)
                .collectionName(collectionName)
                .build();
    }

    /** Similarity-search retriever over the store. */
    @Bean
    public ContentRetriever contentRetriever(
            EmbeddingStore<TextSegment> embeddingStore,
            EmbeddingModel embeddingModel) {
        return EmbeddingStoreContentRetriever.builder()
                .embeddingStore(embeddingStore)
                .embeddingModel(embeddingModel)
                .maxResults(4)
                .minScore(0.4)
                .build();
    }

    /**
     * RAG assistant: content retriever attached, so every chat() call retrieves.
     * Depends on the ingestor bean to guarantee the store is populated first.
     */
    @Bean
    public ReactAssistant reactAssistant(
            ChatModel chatModel,
            ContentRetriever contentRetriever) {
        return AiServices.builder(ReactAssistant.class)
                .chatModel(chatModel)
                .contentRetriever(contentRetriever)
                .chatMemory(MessageWindowChatMemory.withMaxMessages(10))
                .build();
    }

    /** No retriever — the comparison baseline. */
    @Bean
    public RawAssistant rawAssistant(ChatModel chatModel) {
        return AiServices.builder(RawAssistant.class)
                .chatModel(chatModel)
                .build();
    }
}