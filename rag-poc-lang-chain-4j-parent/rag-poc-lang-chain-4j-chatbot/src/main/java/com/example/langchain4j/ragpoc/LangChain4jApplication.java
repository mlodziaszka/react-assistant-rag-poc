package com.example.langchain4j.ragpoc;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point for the LangChain4j side of the PoC. Scanning from
 * com.example.ragpoc picks up ChatController plus ModelConfig/AssistantConfig
 * in the .rag subpackage.
 *
 * <p>Run with: {@code mvn -pl lang-chain-4j spring-boot:run}
 */
@SpringBootApplication
public class LangChain4jApplication {

    static void main(String[] args) {
        SpringApplication.run(LangChain4jApplication.class, args);
    }
}
