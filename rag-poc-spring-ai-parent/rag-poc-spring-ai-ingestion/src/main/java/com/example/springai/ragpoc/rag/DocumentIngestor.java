package com.example.springai.ragpoc.rag;

import com.example.ragpoc.corpus.DocsCorpusReader;
import com.example.ragpoc.corpus.StableIds;
import com.example.ragpoc.corpus.TokenCounter;
import com.example.springai.ragpoc.corpus.Chunker;
import com.example.springai.ragpoc.corpus.HeadingAwareChunker;
import com.example.springai.ragpoc.corpus.TokenChunker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.ContentFormatter;
import org.springframework.ai.document.DefaultContentFormatter;
import org.springframework.ai.document.Document;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

@Component
public class DocumentIngestor implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DocumentIngestor.class);

    private final ObjectProvider<VectorStore> vectorStore;
    private final IngestionProperties props;

    public DocumentIngestor(ObjectProvider<VectorStore> vectorStore, IngestionProperties props) {
        this.vectorStore = vectorStore;
        this.props = props;
    }

    private static int pct(List<Integer> sorted, int p) {
        int idx = (int) Math.ceil(p / 100.0 * sorted.size()) - 1;
        return sorted.get(Math.clamp(idx, 0, sorted.size() - 1));
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        Path corpus = resolveCorpus();
        Chunker chunker = chunker();

        log.info("Corpus     : {}", corpus);
        log.info("Chunker    : {} (maxTokens={}, minTokens={})", chunker.name(), props.maxTokens(), props.minTokens());
        log.info("Mode       : {}", props.dryRun() ? "DRY RUN — nothing will be embedded or written" : "INGEST");

        long readStart = System.nanoTime();
        List<Document> docs = new DocsCorpusReader(corpus).read().stream().map(d -> new Document(StableIds.uuidFor((String) d.metadata().get("natural_key")), d.text(), d.metadata())).toList();
        Duration readTime = Duration.ofNanos(System.nanoTime() - readStart);

        long chunkStart = System.nanoTime();
        List<Document> chunks = chunker.chunkAll(docs);
        Duration chunkTime = Duration.ofNanos(System.nanoTime() - chunkStart);

        applyEmbedExclusions(chunks);
        report(docs, chunks, readTime, chunkTime);

        if (props.dryRun()) {
            log.info("Dry run complete — no embedding calls made, no points written.");
            return;
        }

        writeInBatches(chunks);
    }

    private Path resolveCorpus() {
        if (props.corpusPath() == null || props.corpusPath().isBlank()) {
            throw new IllegalStateException("rag.ingestion.corpus-path is not set. Point it at the docs directory containing metadata.json (e.g. --rag.ingestion.corpus-path=/abs/path/to/docs).");
        }
        Path corpus = Path.of(props.corpusPath()).toAbsolutePath().normalize();
        if (!Files.isDirectory(corpus)) {
            throw new IllegalStateException("Corpus directory does not exist: " + corpus);
        }
        if (!Files.isRegularFile(corpus.resolve("metadata.json"))) {
            throw new IllegalStateException("No metadata.json in " + corpus + " — this must be the docsdownloader dest directory, whose children are the per-source doc folders.");
        }
        return corpus;
    }

    /**
     * Controls what OpenAiEmbeddingModel actually sends.
     */
    private void applyEmbedExclusions(List<Document> chunks) {
        List<String> excluded = props.excludedEmbedMetadataKeys();
        if (excluded.isEmpty()) {
            return;
        }
        ContentFormatter formatter = DefaultContentFormatter.builder().withExcludedEmbedMetadataKeys(excluded).build();
        chunks.forEach(c -> c.setContentFormatter(formatter));
        log.info("Excluded from embedding input: {}", excluded);
    }

    private Chunker chunker() {
        return switch (props.chunker()) {
            case "heading" -> new HeadingAwareChunker(props.maxTokens(), props.minTokens());
            case "token" -> new TokenChunker(props.maxTokens());
            default ->
                    throw new IllegalStateException("Unknown rag.ingestion.chunker '" + props.chunker() + "' (expected: heading, token)");
        };
    }

    /**
     * Corpus shape and what embedding it will cost. Worth printing before the
     * spend, and it doubles as the baseline for comparing chunking strategies.
     */
    private void report(List<Document> docs, List<Document> chunks, Duration readTime, Duration chunkTime) {
        List<Integer> sizes = chunks.stream().map(c -> TokenCounter.count(c.getText())).sorted().toList();
        long totalTokens = sizes.stream().mapToLong(Integer::intValue).sum();

        long embeddedTokens = chunks.stream().mapToLong(c -> TokenCounter.count(c.getFormattedContent(MetadataMode.EMBED))).sum();

        Map<String, Integer> perSource = new TreeMap<>();
        for (Document c : chunks) {
            perSource.merge(String.valueOf(c.getMetadata().get("source")), 1, Integer::sum);
        }

        log.info("---- corpus ----------------------------------------");
        log.info("Documents   : {} (read in {} ms)", docs.size(), readTime.toMillis());
        log.info("Chunks      : {} (chunked in {} ms, {} per doc)", chunks.size(), chunkTime.toMillis(), docs.isEmpty() ? "0" : String.format("%.1f", (double) chunks.size() / docs.size()));
        if (!sizes.isEmpty()) {
            log.info("Chunk tokens: min={} p50={} p95={} max={}", sizes.getFirst(), pct(sizes, 50), pct(sizes, 95), sizes.getLast());
            long over = sizes.stream().filter(s -> s > props.maxTokens()).count();
            if (over > 0) {
                log.warn("Chunk tokens: {} chunk(s) ({}%) exceed the {}-token budget, largest {}", over, String.format("%.1f", 100.0 * over / sizes.size()), props.maxTokens(), sizes.getLast());
            }
        }
        log.info("Chunk text  : {} tokens", totalTokens);
        log.info("Embedded    : {} tokens ({}% over chunk text — metadata prepended by MetadataMode.EMBED)", embeddedTokens, String.format("%+.1f", 100.0 * (embeddedTokens - totalTokens) / totalTokens));
        log.info("Est. cost   : ${} at ${}/1M tokens", String.format("%.4f", embeddedTokens / 1_000_000.0 * props.costPerMTok()), props.costPerMTok());
        perSource.forEach((src, n) -> log.info("  {} {} chunks", String.format("%-16s", src), n));
        log.info("----------------------------------------------------");
    }

    /**
     * Batched writes rather than one giant add(). Keeps a failure from costing
     * the whole run, and each batch's latency is a data point for the p50/p95.
     */
    private void writeInBatches(List<Document> chunks) {
        VectorStore store = vectorStore.getObject();
        int batchSize = props.batchSize();
        List<Long> batchMillis = new ArrayList<>();
        long start = System.nanoTime();

        for (int from = 0; from < chunks.size(); from += batchSize) {
            int to = Math.min(from + batchSize, chunks.size());
            long t0 = System.nanoTime();
            store.add(chunks.subList(from, to));
            long ms = Duration.ofNanos(System.nanoTime() - t0).toMillis();
            batchMillis.add(ms);
            log.info("Wrote {}/{} chunks ({} ms for this batch)", to, chunks.size(), ms);
        }

        Duration total = Duration.ofNanos(System.nanoTime() - start);
        List<Long> sorted = batchMillis.stream().sorted().toList();
        log.info("Ingestion complete: {} chunk(s) in {} s", chunks.size(), total.toSeconds());
        if (!sorted.isEmpty()) {
            log.info("Batch latency: p50={} ms p95={} ms max={} ms", sorted.get(Math.max(0, (int) Math.ceil(0.50 * sorted.size()) - 1)), sorted.get(Math.max(0, (int) Math.ceil(0.95 * sorted.size()) - 1)), sorted.getLast());
        }
    }
}
