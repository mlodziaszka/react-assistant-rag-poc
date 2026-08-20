package com.example.ragpoc.corpus.dto;

import java.util.List;

public record Block(int level, String heading, List<String> path, List<String> lines) {
}
