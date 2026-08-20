package com.example.langchain4j.ragpoc.rag;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param corpusPath   filesystem path to the docsdownloader dest directory — the one containing metadata.json and the per-source dirs.
 * @param maxTokens    upper token budget per chunk.
 * @param minTokens    chunks smaller than this are dropped.
 * @param batchSize    chunks per embed + addAll round trip.
 * @param dryRun       read and chunk, report statistics, embed nothing.
 * @param costPerMTok  USD per million embedding tokens, for the cost estimate.
 */
@ConfigurationProperties(prefix = "rag.ingestion")
public record IngestionProperties(
        String corpusPath,
        Integer maxTokens,
        Integer minTokens,
        Integer batchSize,
        Boolean dryRun,
        Double costPerMTok
) {
    public IngestionProperties {
        maxTokens = maxTokens == null ? 1500 : maxTokens;
        minTokens = minTokens == null ? 64 : minTokens;
        batchSize = batchSize == null ? 200 : batchSize;
        dryRun = dryRun != null && dryRun;
        costPerMTok = costPerMTok == null ? 0.02 : costPerMTok;
    }
}
