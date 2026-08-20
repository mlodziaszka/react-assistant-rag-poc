package com.example.langchain4j.ragpoc.corpus;

import dev.langchain4j.data.document.Document;

import java.util.List;

public interface Chunker {

    List<Document> chunk(Document doc);

    /**
     * Short identifier stamped onto every chunk's metadata, so a collection can
     * be attributed to the strategy that produced it.
     */
    String name();

    default List<Document> chunkAll(List<Document> docs) {
        return docs.stream().flatMap(d -> chunk(d).stream()).toList();
    }
}
