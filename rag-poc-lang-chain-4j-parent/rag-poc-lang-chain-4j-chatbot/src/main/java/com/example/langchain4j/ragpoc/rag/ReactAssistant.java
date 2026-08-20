package com.example.langchain4j.ragpoc.rag;

import dev.langchain4j.service.SystemMessage;

/**
 * The heart of the LangChain4j approach: a plain Java interface.
 * <p>
 * Contrast with Spring AI: there, RAG was a QuestionAnswerAdvisor attached to a
 * ChatClient builder. Same three steps, different vocabulary — advisor-on-a-
 * client vs retriever-on-a-declarative-interface. This interface style is the
 * more Java-idiomatic of the two: the contract is a typed method signature.
 */
public interface ReactAssistant {

    @SystemMessage("""
            You are a React learning assistant. You answer questions about
            React and its ecosystem — React Native, React Router, Redux
            Toolkit, React Redux, TanStack Query and Zustand — using only
            the provided context. If the context does not contain the
            answer, say you don't know rather than guessing, and do not
            fall back on what you already know about these libraries.
            """)
    String chat(String question);
}
