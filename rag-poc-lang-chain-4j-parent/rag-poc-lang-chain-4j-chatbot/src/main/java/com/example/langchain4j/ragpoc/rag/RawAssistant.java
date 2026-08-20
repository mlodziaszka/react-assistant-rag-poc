package com.example.langchain4j.ragpoc.rag;

/**
 * Assistant with NO content retriever wired in.
 */
public interface RawAssistant {
    String chat(String question);
}
