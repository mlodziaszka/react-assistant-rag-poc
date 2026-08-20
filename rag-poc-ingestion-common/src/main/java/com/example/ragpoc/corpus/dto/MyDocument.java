package com.example.ragpoc.corpus.dto;

import java.util.Map;

public record MyDocument(String text, Map<String, Object> metadata) {
}
