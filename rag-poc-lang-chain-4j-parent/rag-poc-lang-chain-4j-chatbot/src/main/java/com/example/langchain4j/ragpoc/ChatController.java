package com.example.langchain4j.ragpoc;

import com.example.langchain4j.ragpoc.rag.RawAssistant;
import com.example.langchain4j.ragpoc.rag.ReactAssistant;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ChatController {

    private final ReactAssistant ragAssistant;
    private final RawAssistant rawAssistant;

    public ChatController(ReactAssistant ragAssistant, RawAssistant rawAssistant) {
        this.ragAssistant = ragAssistant;
        this.rawAssistant = rawAssistant;
    }

    /**
     * RAG-grounded answer.
     */
    @GetMapping("/ask")
    public String ask(@RequestParam String question) {
        return ragAssistant.chat(question);
    }

    /**
     * No retrieval — for comparison.
     */
    @GetMapping("/ask-raw")
    public String askRaw(@RequestParam String question) {
        return rawAssistant.chat(question);
    }
}
