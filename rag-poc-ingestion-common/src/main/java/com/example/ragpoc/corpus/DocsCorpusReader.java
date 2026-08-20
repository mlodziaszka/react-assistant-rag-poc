package com.example.ragpoc.corpus;

import com.example.ragpoc.corpus.dto.MyDocument;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

/**
 * Reads a docsdownloader dest directory into Spring AI Documents.
 * Layout: {@code <dest>/<source-key>/<rel-path>}, with {@code <dest>/metadata.json}.
 * Framework + URL are derived from the source table keyed by the top dir.
 */
public class DocsCorpusReader {

    private static final Set<String> DOC_EXT = Set.of("md", "mdx", "markdown");

    private final Path dest;
    private final CorpusManifest manifest;

    public DocsCorpusReader(Path dest) throws IOException {
        this.dest = dest;
        this.manifest = new CorpusManifest(dest.resolve("metadata.json"));
    }

    private static boolean isDocFile(Path p) {
        String name = p.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot >= 0 && DOC_EXT.contains(name.substring(dot + 1).toLowerCase());
    }

    /**
     * One raw Document per source file; body is the full file text.
     */
    public List<MyDocument> read() {
        List<MyDocument> docs = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(dest)) {
            walk.filter(Files::isRegularFile).filter(DocsCorpusReader::isDocFile).forEach(path -> docs.add(toDocument(path)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return docs;
    }

    private MyDocument toDocument(Path path) {
        Path rel = dest.relativize(path);
        String sourceKey = rel.getName(0).toString(); // top dir = source key
        String relPath = rel.subpath(1, rel.getNameCount()).toString().replace('\\', '/'); // path within source
        var source = manifest.source(sourceKey);

        String text;
        try {
            text = Files.readString(path);
        } catch (IOException e) {
            throw new UncheckedIOException("reading " + path, e);
        }

        Map<String, Object> md = new HashMap<>();
        md.put("source", sourceKey);
        md.put("framework", source.framework());
        md.put("url", manifest.url(sourceKey, relPath));
        md.put("repo_path", relPath);
        md.put("commit", source.commit());
        md.put("natural_key", naturalKey(sourceKey, relPath));
        return new MyDocument(text, md);
    }

    /**
     * Stable identity for a source file, independent of where the corpus is
     * checked out. Feeds {@link StableIds#uuidFor(String)} so re-ingesting
     * upserts instead of duplicating.
     */
    public static String naturalKey(String sourceKey, String relPath) {
        return sourceKey + "/" + relPath;
    }
}