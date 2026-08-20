package com.example.ragpoc.corpus;

import com.example.ragpoc.corpus.dto.CorpusMetadata;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Loads metadata.json and indexes sources by their key.
 */
public class CorpusManifest {

    private final Map<String, CorpusMetadata.SourceMeta> byKey;

    CorpusManifest(Path metadataJson) throws IOException {
        var meta = new ObjectMapper().readValue(Files.readString(metadataJson), CorpusMetadata.class);
        this.byKey = meta.sources().stream().collect(Collectors.toMap(CorpusMetadata.SourceMeta::key, Function.identity()));
    }

    /**
     * Canonical docs URL from a file's path within its source dir.
     */
    public String url(String sourceKey, String relPath) {
        String base = source(sourceKey).urlBase();
        String rel = stripDocExtension(relPath);
        if (rel.endsWith("/index")) {
            rel = rel.substring(0, rel.length() - "/index".length());
        } else if (rel.equals("index")) {
            rel = "";
        }
        base = base.replaceAll("/+$", "");
        return rel.isEmpty() ? base : base + "/" + rel;
    }

    public CorpusMetadata.SourceMeta source(String key) {
        var s = byKey.get(key);
        if (s == null) {
            throw new IllegalArgumentException("no source in metadata for key: " + key);
        }
        return s;
    }

    private String stripDocExtension(String path) {
        int dot = path.lastIndexOf('.');
        if (dot < 0) return path;
        String ext = path.substring(dot).toLowerCase();
        return switch (ext) {
            case ".md", ".mdx", ".markdown" -> path.substring(0, dot);
            default -> path;
        };
    }
}
