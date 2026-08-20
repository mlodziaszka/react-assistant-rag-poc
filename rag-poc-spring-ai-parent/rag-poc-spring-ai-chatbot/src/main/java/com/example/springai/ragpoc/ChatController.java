package com.example.springai.ragpoc;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ChatController {

    private final ChatClient ragChatClient;
    private final ChatClient rawChatClient;

    public ChatController(ChatClient.Builder builder, VectorStore vectorStore) {

        this.ragChatClient = builder.clone().defaultAdvisors(QuestionAnswerAdvisor.builder(vectorStore).searchRequest(SearchRequest.builder().topK(4)
                .similarityThreshold(0.4) // measured: real scores cluster 0.46-0.70, so 0.5 cut valid hits
                .build()).build()).build();
        this.rawChatClient = builder.clone().build();
    }

    /**
     * RAG-grounded answer.
     */
    @GetMapping("/ask")
    public String ask(@RequestParam String question) {
        return ragChatClient.prompt().system("""
                You are a React learning assistant. You answer questions about
                React and its ecosystem — React Native, React Router, Redux
                Toolkit, React Redux, TanStack Query and Zustand — using only
                the provided context. If the context does not contain the
                answer, say you don't know rather than guessing, and do not
                fall back on what you already know about these libraries.
                """).user(question).call().content();
    }

    /**
     * No retrieval — for comparison, to see what RAG actually adds.
     */
    @GetMapping("/ask-raw")
    public String askRaw(@RequestParam String question) {
        return rawChatClient.prompt().user(question).call().content();
    }
}