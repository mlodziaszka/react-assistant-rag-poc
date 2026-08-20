package com.example.springai.ragpoc.corpus;

import org.springframework.ai.document.Document;
import java.util.List;

public interface Chunker {

    List<Document> chunk(Document doc);

    /**
     * Short identifier stamped onto every chunk's metadata, so a collection can
     * be attributed to the strategy that produced it — and so two strategies can
     * be scored against the same golden question set.
     */
    String name();

    default List<Document> chunkAll(List<Document> docs) {
        return docs.stream().flatMap(d -> chunk(d).stream()).toList();
    }
}
