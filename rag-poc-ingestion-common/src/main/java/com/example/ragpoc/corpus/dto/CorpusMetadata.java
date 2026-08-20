package com.example.ragpoc.corpus.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record CorpusMetadata(@JsonProperty("generated_at") String generatedAt, List<SourceMeta> sources) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SourceMeta(String key, String framework, @JsonProperty("url_base") String urlBase, String commit) {
    }
}