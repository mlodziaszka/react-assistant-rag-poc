package com.example.ragpoc.corpus;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Deterministic document IDs derived from a natural key.
 */
public final class StableIds {

    private StableIds() {
    }

    /**
     * Stable UUID for a natural key such as {@code "react/learn/hooks.md"} or
     * {@code "react/learn/hooks.md::3"}.
     */
    public static String uuidFor(String naturalKey) {
        return UUID.nameUUIDFromBytes(naturalKey.getBytes(StandardCharsets.UTF_8)).toString();
    }
}
