package com.example.ragpoc.corpus;

import com.knuddels.jtokkit.Encodings;
import com.knuddels.jtokkit.api.Encoding;
import com.knuddels.jtokkit.api.EncodingType;

/**
 * The single ruler for token counts across the project.
 */
public final class TokenCounter {

    // Lazy registry: the encoding tables are only loaded on first use, and the
    // Encoding instance is thread-safe and worth reusing.
    private static final Encoding CL100K =
            Encodings.newLazyEncodingRegistry().getEncoding(EncodingType.CL100K_BASE);

    private TokenCounter() {
    }

    public static int count(String text) {
        return text == null || text.isEmpty() ? 0 : CL100K.countTokens(text);
    }
}
