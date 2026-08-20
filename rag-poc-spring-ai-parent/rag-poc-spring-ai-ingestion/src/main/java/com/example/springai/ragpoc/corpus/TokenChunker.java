package com.example.springai.ragpoc.corpus;

import com.example.ragpoc.corpus.MarkdownClean;
import com.example.ragpoc.corpus.StableIds;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Naive baseline: clean the text, then split on token count with no regard for
 * document structure. Exists to be beaten — it's the control that makes
 * {@link HeadingAwareChunker}'s retrieval scores mean something.
 */
public class TokenChunker implements Chunker {

    private final TokenTextSplitter splitter;

    public TokenChunker(int chunkTokens) {
        this.splitter = new TokenTextSplitter(chunkTokens, 350, 5, 10_000, true, List.of('.', '?', '!', '\n'));
    }

    @Override
    public String name() {
        return "token";
    }

    @Override
    public List<Document> chunk(Document doc) {
        String cleaned = MarkdownClean.stripFrontmatterAndMdx(doc.getText());

        String parentKey = (String) doc.getMetadata().get("natural_key");
        if (parentKey == null) {
            parentKey = doc.getId();
        }

        var prepared = new Document(cleaned, doc.getMetadata());
        List<Document> split = splitter.apply(List.of(prepared));

        List<Document> out = new ArrayList<>(split.size());
        for (int i = 0; i < split.size(); i++) {
            Map<String, Object> md = new HashMap<>(split.get(i).getMetadata());
            md.put("chunk_index", i);
            md.put("chunker", name());
            out.add(new Document(StableIds.uuidFor(parentKey + "::" + i), split.get(i).getText(), md));
        }
        return out;
    }
}
