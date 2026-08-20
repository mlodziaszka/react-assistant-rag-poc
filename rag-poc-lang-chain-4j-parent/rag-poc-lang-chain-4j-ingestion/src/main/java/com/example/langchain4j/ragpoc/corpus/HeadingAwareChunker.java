package com.example.langchain4j.ragpoc.corpus;

import com.example.ragpoc.corpus.HeadingAwareChunkerUtil;
import com.example.ragpoc.corpus.MarkdownClean;
import com.example.ragpoc.corpus.StableIds;
import com.example.ragpoc.corpus.dto.Chunk;
import dev.langchain4j.data.document.Document;
import dev.langchain4j.data.document.Metadata;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Splits on markdown heading structure, then packs sections up to a token
 * budget — so a chunk is a coherent section rather than an arbitrary window.
 */
public class HeadingAwareChunker implements Chunker {

    /**
     * Metadata key carrying the chunk's Qdrant point ID.
     *
     * <p>LangChain4j's Document has no ID field of its own — unlike Spring AI's,
     * where the ID is a constructor argument. The ID therefore travels in
     * metadata and is handed to
     * {@code EmbeddingStore.addAll(ids, embeddings, segments)} at write time.
     * Without that, {@code EmbeddingStoreIngestor} generates a random ID per
     * write and re-running duplicates the entire corpus.
     */
    public static final String POINT_ID = "point_id";

    private final int maxTokens, minTokens;

    public HeadingAwareChunker(int maxTokens, int minTokens) {
        this.maxTokens = maxTokens;
        this.minTokens = minTokens;
    }

    @Override
    public String name() {
        return "heading";
    }

    @Override
    public List<Document> chunk(Document doc) {
        String body = MarkdownClean.stripFrontmatterAndMdx(doc.text());
        List<Chunk> packed = HeadingAwareChunkerUtil.chunk(body, minTokens, maxTokens);

        String parentKey = doc.metadata().getString("natural_key");

        List<Document> out = new ArrayList<>(packed.size());
        int i = 0;
        for (Chunk c : packed) {
            if (packed.size() > 1 && HeadingAwareChunkerUtil.tok(c.text()) < minTokens) continue;
            Map<String, Object> md = new HashMap<>(doc.metadata().toMap());
            md.put("heading_path", String.join(" > ", c.path()));
            md.put("chunk_index", i);
            md.put("chunker", name());
            md.put(POINT_ID, StableIds.uuidFor(parentKey + "::" + i));

            out.add(Document.from(c.text(), Metadata.from(md)));
            i++;
        }
        return out;
    }
}
