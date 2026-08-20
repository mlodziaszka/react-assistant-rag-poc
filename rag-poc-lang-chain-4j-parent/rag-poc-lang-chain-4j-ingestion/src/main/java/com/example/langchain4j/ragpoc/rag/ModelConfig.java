package com.example.langchain4j.ragpoc.rag;

import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.model.openai.OpenAiEmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Manually constructs the model beans that the LangChain4j Spring Boot starters
 * would otherwise autoconfigure.
 * <p>
 * Only ONE ChatModel bean (Anthropic) and ONE EmbeddingModel bean (OpenAI)
 * exist in the context, so everything downstream injects them unambiguously by
 * type — the same clean split we had before, just without the starters.
 */
@Configuration
public class ModelConfig {

    @Bean
    public EmbeddingModel embeddingModel(
            @Value("${app.openai.api-key}") String apiKey,
            @Value("${app.openai.embedding-model-name}") String modelName,
            @Value("${app.openai.max-retries:10}") int maxRetries) {
        return OpenAiEmbeddingModel.builder()
                .apiKey(apiKey)
                .modelName(modelName)
                .maxRetries(maxRetries)
                .build();
    }
}
