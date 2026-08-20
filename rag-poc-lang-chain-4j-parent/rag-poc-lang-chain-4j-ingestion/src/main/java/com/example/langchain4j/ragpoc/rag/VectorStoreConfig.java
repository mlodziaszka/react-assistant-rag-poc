package com.example.langchain4j.ragpoc.rag;

import dev.langchain4j.data.segment.TextSegment;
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
import org.springframework.context.annotation.Lazy;

import java.util.concurrent.ExecutionException;

/**
 * The Qdrant store, wired by hand.
 */
@Configuration
public class VectorStoreConfig {

    private static final Logger log = LoggerFactory.getLogger(VectorStoreConfig.class);

    /**
     * {@code @Lazy} so the dry-run profile never touches Qdrant: this bean is
     * the only thing that opens a connection, and DocumentIngestor resolves it
     * through an ObjectProvider only on the write path.
     */
    @Bean
    @Lazy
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
}
