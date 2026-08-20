package com.example.langchain4j.ragpoc.rag;

import dev.langchain4j.model.anthropic.AnthropicChatModel;
import dev.langchain4j.model.chat.ChatModel;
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
    public ChatModel chatModel(
            @Value("${app.anthropic.api-key}") String apiKey,
            @Value("${app.anthropic.model-name}") String modelName,
            @Value("${app.anthropic.temperature}") Double temperature,
            @Value("${app.anthropic.max-tokens}") Integer maxTokens) {
        return AnthropicChatModel.builder()
                .apiKey(apiKey)
                .modelName(modelName)      // accepts the model-id string directly
                .temperature(temperature)
                .maxTokens(maxTokens)
                .build();
    }

    @Bean
    public EmbeddingModel embeddingModel(
            @Value("${app.openai.api-key}") String apiKey,
            @Value("${app.openai.embedding-model-name}") String modelName) {
        return OpenAiEmbeddingModel.builder()
                .apiKey(apiKey)
                .modelName(modelName)
                .build();
    }
}
