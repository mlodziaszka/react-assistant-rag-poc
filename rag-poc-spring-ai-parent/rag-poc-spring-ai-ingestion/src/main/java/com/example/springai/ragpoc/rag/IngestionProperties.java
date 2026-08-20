package com.example.springai.ragpoc.rag;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * @param corpusPath   filesystem path to the docsdownloader dest directory —
 *                     the one containing metadata.json and the per-source dirs.
 * @param chunker      "heading" or "token"; see the Chunker implementations.
 * @param maxTokens    upper token budget per chunk.
 * @param minTokens    chunks smaller than this are dropped (heading chunker).
 * @param batchSize    chunks per VectorStore.add call.
 * @param dryRun       read and chunk, report statistics, embed nothing.
 * @param costPerMTok  USD per million embedding tokens, for the cost estimate.
 * @param excludedEmbedMetadataKeys metadata keys kept out of the embedding input.
 */
@ConfigurationProperties(prefix = "rag.ingestion")
public record IngestionProperties(
        String corpusPath,
        String chunker,
        Integer maxTokens,
        Integer minTokens,
        Integer batchSize,
        Boolean dryRun,
        Double costPerMTok,
        List<String> excludedEmbedMetadataKeys
) {
    public IngestionProperties {
        chunker = chunker == null ? "heading" : chunker;
        maxTokens = maxTokens == null ? 800 : maxTokens;
        minTokens = minTokens == null ? 64 : minTokens;
        batchSize = batchSize == null ? 200 : batchSize;
        dryRun = dryRun != null && dryRun;
        costPerMTok = costPerMTok == null ? 0.02 : costPerMTok;
        excludedEmbedMetadataKeys = excludedEmbedMetadataKeys == null ? List.of() : excludedEmbedMetadataKeys;
    }
}
