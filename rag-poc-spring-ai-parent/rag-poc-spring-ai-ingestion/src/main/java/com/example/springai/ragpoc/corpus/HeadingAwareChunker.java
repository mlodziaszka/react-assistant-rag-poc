package com.example.springai.ragpoc.corpus;

import com.example.ragpoc.corpus.HeadingAwareChunkerUtil;
import com.example.ragpoc.corpus.MarkdownClean;
import com.example.ragpoc.corpus.StableIds;
import com.example.ragpoc.corpus.dto.Chunk;
import org.springframework.ai.document.Document;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Splits on markdown heading structure, then packs sections up to a token
 * budget — so a chunk is a coherent section rather than an arbitrary window.
 */
public class HeadingAwareChunker implements Chunker {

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
        String body = MarkdownClean.stripFrontmatterAndMdx(doc.getText());
        List<Chunk> packed = HeadingAwareChunkerUtil.chunk(body, minTokens, maxTokens);

        String parentKey = (String) doc.getMetadata().get("natural_key");
        if (parentKey == null) {
            parentKey = doc.getId();
        }

        List<Document> out = new ArrayList<>(packed.size());
        int i = 0;
        for (Chunk c : packed) {
            if (packed.size() > 1 && HeadingAwareChunkerUtil.tok(c.text()) < minTokens) continue;
            Map<String, Object> md = new HashMap<>(doc.getMetadata());
            md.put("heading_path", List.copyOf(c.path()));
            md.put("chunk_index", i);
            md.put("chunker", name());
            out.add(new Document(StableIds.uuidFor(parentKey + "::" + i), c.text(), md));
            i++;
        }
        return out;
    }
}
