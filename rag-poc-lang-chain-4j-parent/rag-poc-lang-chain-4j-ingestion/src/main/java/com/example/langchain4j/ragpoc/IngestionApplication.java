package com.example.langchain4j.ragpoc;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * One-shot ingestion job: read the docs corpus, chunk it, embed it, write it to
 * Qdrant, exit. The chatbot module is a separate process that only queries the
 * store this job populates.
 *
 * <p>Cost the run before paying for it:
 * {@code mvn -pl rag-poc-lang-chain-4j-ingestion spring-boot:run -Dspring-boot.run.profiles=dry-run}
 *
 * <p>Then ingest for real:
 * {@code mvn -pl rag-poc-lang-chain-4j-ingestion spring-boot:run}
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class IngestionApplication {

    static void main(String[] args) {
        new SpringApplicationBuilder(IngestionApplication.class)
                .web(WebApplicationType.NONE)
                .run(args)
                .close();
    }
}
