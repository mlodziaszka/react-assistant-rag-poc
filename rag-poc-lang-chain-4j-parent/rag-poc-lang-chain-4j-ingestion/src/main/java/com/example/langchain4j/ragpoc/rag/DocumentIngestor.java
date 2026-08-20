package com.example.langchain4j.ragpoc.rag;

import com.example.langchain4j.ragpoc.corpus.Chunker;
import com.example.langchain4j.ragpoc.corpus.HeadingAwareChunker;
import com.example.ragpoc.corpus.DocsCorpusReader;
import com.example.ragpoc.corpus.TokenCounter;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.Metadata;
import dev.langchain4j.data.embedding.Embedding;
import dev.langchain4j.data.segment.TextSegment;
import dev.langchain4j.model.embedding.EmbeddingModel;
import dev.langchain4j.store.embedding.EmbeddingStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

/**
 * One-shot ingestion.
 */
@Component
public class DocumentIngestor implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DocumentIngestor.class);

    private final ObjectProvider<EmbeddingStore<TextSegment>> embeddingStore;
    private final EmbeddingModel embeddingModel;
    private final IngestionProperties props;

    public DocumentIngestor(ObjectProvider<EmbeddingStore<TextSegment>> embeddingStore,
                            EmbeddingModel embeddingModel,
                            IngestionProperties props) {
        this.embeddingStore = embeddingStore;
        this.embeddingModel = embeddingModel;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        Path corpus = resolveCorpus();
        Chunker chunker = new HeadingAwareChunker(props.maxTokens(), props.minTokens());

        log.info("Corpus     : {}", corpus);
        log.info("Chunker    : {} (maxTokens={}, minTokens={})", chunker.name(), props.maxTokens(), props.minTokens());
        log.info("Mode       : {}", props.dryRun() ? "DRY RUN — nothing will be embedded or written" : "INGEST");

        long readStart = System.nanoTime();
        List<Document> docs = new DocsCorpusReader(corpus).read().stream()
                .map(d -> Document.from(d.text(), Metadata.from(d.metadata())))
                .toList();
        Duration readTime = Duration.ofNanos(System.nanoTime() - readStart);

        long chunkStart = System.nanoTime();
        List<Document> chunks = chunker.chunkAll(docs);
        Duration chunkTime = Duration.ofNanos(System.nanoTime() - chunkStart);

        report(docs, chunks, readTime, chunkTime);

        if (props.dryRun()) {
            log.info("Dry run complete — no embedding calls made, no points written.");
            return;
        }

        writeInBatches(chunks);
    }

    private Path resolveCorpus() {
        if (props.corpusPath() == null || props.corpusPath().isBlank()) {
            throw new IllegalStateException(
                    "rag.ingestion.corpus-path is not set. Point it at the docs directory "
                    + "containing metadata.json (e.g. --rag.ingestion.corpus-path=/abs/path/to/docs).");
        }
        Path corpus = Path.of(props.corpusPath()).toAbsolutePath().normalize();
        if (!Files.isDirectory(corpus)) {
            throw new IllegalStateException("Corpus directory does not exist: " + corpus);
        }
        if (!Files.isRegularFile(corpus.resolve("metadata.json"))) {
            throw new IllegalStateException(
                    "No metadata.json in " + corpus + " — this must be the docsdownloader dest "
                    + "directory, whose children are the per-source doc folders.");
        }
        return corpus;
    }

    /**
     * Corpus shape and what embedding it will cost. Worth printing before the
     * spend, and it makes the two frameworks' runs directly comparable.
     */
    private void report(List<Document> docs, List<Document> chunks, Duration readTime, Duration chunkTime) {
        List<Integer> sizes = chunks.stream()
                .map(c -> TokenCounter.count(c.text()))
                .sorted()
                .toList();
        long totalTokens = sizes.stream().mapToLong(Integer::intValue).sum();

        Map<String, Integer> perSource = new TreeMap<>();
        for (Document c : chunks) {
            perSource.merge(String.valueOf(c.metadata().getString("source")), 1, Integer::sum);
        }

        log.info("---- corpus ----------------------------------------");
        log.info("Documents   : {} (read in {} ms)", docs.size(), readTime.toMillis());
        log.info("Chunks      : {} (chunked in {} ms, {} per doc)",
                chunks.size(), chunkTime.toMillis(),
                docs.isEmpty() ? "0" : String.format("%.1f", (double) chunks.size() / docs.size()));
        if (!sizes.isEmpty()) {
            log.info("Chunk tokens: min={} p50={} p95={} max={}",
                    sizes.getFirst(), pct(sizes, 50), pct(sizes, 95), sizes.getLast());
            long over = sizes.stream().filter(s -> s > props.maxTokens()).count();
            if (over > 0) {
                log.warn("Chunk tokens: {} chunk(s) ({}%) exceed the {}-token budget, largest {}",
                        over, String.format("%.1f", 100.0 * over / sizes.size()),
                        props.maxTokens(), sizes.getLast());
            }
        }
        log.info("Est. tokens : {}", totalTokens);
        log.info("Est. cost   : ${} at ${}/1M tokens",
                String.format("%.4f", totalTokens / 1_000_000.0 * props.costPerMTok()), props.costPerMTok());
        perSource.forEach((src, n) -> log.info("  {} {} chunks", String.format("%-16s", src), n));
        log.info("----------------------------------------------------");
    }

    private static int pct(List<Integer> sorted, int p) {
        int idx = (int) Math.ceil(p / 100.0 * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(idx, sorted.size() - 1)));
    }

    /**
     * Embed a batch, then write it under the chunks' own stable IDs. Batched
     * rather than one giant call so a failure costs one batch, and each batch's
     * latency is a comparable data point against the Spring AI run.
     */
    private void writeInBatches(List<Document> chunks) {
        EmbeddingStore<TextSegment> store = embeddingStore.getObject();
        int batchSize = props.batchSize();
        List<Long> batchMillis = new ArrayList<>();
        long start = System.nanoTime();

        for (int from = 0; from < chunks.size(); from += batchSize) {
            int to = Math.min(from + batchSize, chunks.size());
            List<Document> batch = chunks.subList(from, to);
            long t0 = System.nanoTime();

            List<TextSegment> segments = batch.stream()
                    .map(d -> TextSegment.from(d.text(), d.metadata()))
                    .toList();
            List<String> ids = batch.stream()
                    .map(d -> d.metadata().getString(HeadingAwareChunker.POINT_ID))
                    .toList();
            List<Embedding> embeddings = embeddingModel.embedAll(segments).content();
            store.addAll(ids, embeddings, segments);

            long ms = Duration.ofNanos(System.nanoTime() - t0).toMillis();
            batchMillis.add(ms);
            log.info("Wrote {}/{} chunks ({} ms for this batch)", to, chunks.size(), ms);
        }

        Duration total = Duration.ofNanos(System.nanoTime() - start);
        List<Long> sorted = batchMillis.stream().sorted().toList();
        log.info("Ingestion complete: {} chunk(s) in {} s", chunks.size(), total.toSeconds());
        if (!sorted.isEmpty()) {
            log.info("Batch latency: p50={} ms p95={} ms max={} ms",
                    sorted.get(Math.max(0, (int) Math.ceil(0.50 * sorted.size()) - 1)),
                    sorted.get(Math.max(0, (int) Math.ceil(0.95 * sorted.size()) - 1)),
                    sorted.getLast());
        }
    }
}
