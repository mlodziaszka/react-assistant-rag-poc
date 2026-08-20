package com.example.ragpoc.corpus;

import com.example.ragpoc.corpus.dto.Block;
import com.example.ragpoc.corpus.dto.Chunk;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Heading-anchored chunker that never splits inside a fenced code block.
 * Strips frontmatter/MDX, splits on headings, packs small sections up to
 * maxTokens, keeps code fences atomic, records heading_path. Token counts come
 * from {@link TokenCounter}.
 */
public class HeadingAwareChunkerUtil {

    private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(.*?)\\s*#*\\s*$");
    private static final Pattern ANCHOR = Pattern.compile("\\s*\\{/\\*.*?\\*/}\\s*$");
    //private static final Pattern ANCHOR2 = Pattern.compile("\\s*\\{/\\*.*?\\*/\\}\\s*$");
    private static final Pattern FENCE = Pattern.compile("^\\s*(`{3,}|~{3,})");

    public static List<Chunk> chunk(String text, int minTokens, int maxTokens) {
        return rebalance(pack(blocks(text), minTokens, maxTokens), maxTokens);
    }

    public static int tok(String s) {
        return TokenCounter.count(s);
    }

    private static boolean isFence(String l) {
        return FENCE.matcher(l).find();
    }

    private static int flush(List<Chunk> out, StringBuilder buf, List<String> path) {
        String t = buf.toString().strip();
        if (!t.isEmpty()) out.add(new Chunk(t, path));
        buf.setLength(0);
        return 0;
    }

    private static String text(Block b) {
        StringBuilder sb = new StringBuilder();
        if (!b.heading().isEmpty()) sb.repeat("#", b.level()).append(' ').append(b.heading());
        for (String l : b.lines()) sb.append(!sb.isEmpty() ? "\n" : "").append(l);
        return sb.toString().strip();
    }

    private static int fences(CharSequence text) {
        int n = 0;
        for (String line : text.toString().split("\n", -1)) if (isFence(line)) n++;
        return n;
    }

    /**
     * Split body into heading-anchored blocks; '#' inside a fence can't split.
     */
    private static List<Block> blocks(String body) {
        List<Block> out = new ArrayList<>();
        List<int[]> levels = new ArrayList<>();   // heading levels, parallel to path
        List<String> path = new ArrayList<>();
        Block cur = new Block(0, "", List.of(), new ArrayList<>());
        boolean inFence = false;
        String marker = "";

        for (String line : body.split("\n", -1)) {
            if (isFence(line)) {
                String m = line.trim().substring(0, 3);
                if (!inFence) {
                    inFence = true;
                    marker = m;
                } else if (line.trim().startsWith(marker)) {
                    inFence = false;
                }
                cur.lines().add(line);
                continue;
            }
            if (inFence) {
                cur.lines().add(line);
                continue;
            }

            Matcher h = HEADING.matcher(line);
            if (!h.matches()) {
                cur.lines().add(line);
                continue;
            }

            if (!cur.heading().isEmpty() || !cur.lines().isEmpty()) out.add(cur);
            int level = h.group(1).length();
            while (!levels.isEmpty() && levels.getLast()[0] >= level) {
                levels.removeLast();
                path.removeLast();
            }
            levels.add(new int[]{level});
            path.add(ANCHOR.matcher(h.group(2)).replaceAll("").trim());
            cur = new Block(level, path.getLast(), List.copyOf(path), new ArrayList<>());
        }
        if (!cur.heading().isEmpty() || !cur.lines().isEmpty()) out.add(cur);
        return out;
    }

    /**
     * Pack small blocks up to maxTokens; oversized ones split atomically.
     */
    private static List<Chunk> pack(List<Block> blocks, int minTokens, int maxTokens) {
        List<Chunk> out = new ArrayList<>();
        StringBuilder buf = new StringBuilder();
        List<String> path = null;
        int bufTok = 0;

        for (Block b : blocks) {
            String text = text(b);
            if (text.isEmpty()) continue;
            int t = tok(text);

            if (t > maxTokens) {
                bufTok = flush(out, buf, path);
                path = null;
                out.addAll(splitBig(text, b.path(), maxTokens));
                continue;
            }
            if (bufTok + t > maxTokens && bufTok >= minTokens) {
                bufTok = flush(out, buf, path);
                path = null;
            }
            if (path == null) path = b.path();
            if (!buf.isEmpty()) buf.append('\n');
            buf.append(text);
            bufTok += t;
        }
        flush(out, buf, path);
        return out;
    }

    /**
     * Safety net: never emit a chunk that ends mid-fence.
     *
     * <p>On the current corpus this never merges anything — MarkdownClean
     * already closes the one upstream file with an unterminated fence, so every
     * document reaches here balanced. It stays as insurance against a future
     * source, with a ceiling: merging was previously unbounded, so a single
     * malformed document could have glued its entire remainder into one chunk.
     */
    private static List<Chunk> rebalance(List<Chunk> chunks, int maxTokens) {
        int ceiling = 2 * maxTokens;
        List<Chunk> out = new ArrayList<>(chunks.size());
        for (int i = 0; i < chunks.size(); i++) {
            Chunk start = chunks.get(i);
            StringBuilder text = new StringBuilder(start.text());
            int fences = fences(text);
            while ((fences & 1) == 1 && i + 1 < chunks.size() && tok(text.toString()) < ceiling) {
                String next = chunks.get(++i).text();
                text.append("\n\n").append(next);
                fences += fences(next);
            }
            out.add(new Chunk(text.toString(), start.path()));
        }
        while (out.size() >= 2 && (fences(out.getLast().text()) & 1) == 1) {
            Chunk last = out.removeLast(), prev = out.removeLast();
            out.add(new Chunk(prev.text() + "\n\n" + last.text(), prev.path()));
        }
        return out;
    }

    /**
     * Split a big block along atomic units (each code fence is one unit).
     */
    private static List<Chunk> splitBig(String text, List<String> path, int maxTokens) {
        List<Chunk> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int curTok = 0;
        for (String unit : units(text)) {
            for (String piece : fitToBudget(unit, maxTokens)) {
                int u = tok(piece);
                if (!cur.isEmpty() && curTok + u > maxTokens) {
                    out.add(new Chunk(cur.toString().strip(), path));
                    cur.setLength(0);
                    curTok = 0;
                }
                if (!cur.isEmpty()) cur.append("\n\n");
                cur.append(piece);
                curTok += u;
            }
        }
        if (!cur.isEmpty()) out.add(new Chunk(cur.toString().strip(), path));
        return out;
    }

    /**
     * Break an over-budget unit down to line boundaries.
     *
     * <p>{@link #units(String)} ends a prose unit only at a blank line, so a
     * markdown table or a list written without blank lines between its items is
     * a single unit however long it runs — react-native/colors.md is one
     * 145-line block. Those units used to reach {@code splitBig} intact and be
     * emitted whole, which is where the multi-thousand-token chunks came from.
     *
     * <p>A code fence still stays atomic at any size: splitting a function in
     * half costs more in retrieval quality than an oversized chunk does.
     *
     * <p>Summing per-line counts slightly overestimates, since BPE merges run
     * across newlines — it errs toward smaller chunks, which is the safe side.
     */
    private static List<String> fitToBudget(String unit, int maxTokens) {
        if (isFence(unit.split("\n", 2)[0]) || tok(unit) <= maxTokens) {
            return List.of(unit);
        }
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int curTok = 0;
        for (String line : unit.split("\n", -1)) {
            int t = tok(line);
            if (!cur.isEmpty() && curTok + t > maxTokens) {
                out.add(cur.toString());
                cur.setLength(0);
                curTok = 0;
            }
            if (!cur.isEmpty()) cur.append('\n');
            cur.append(line);
            curTok += t;
        }
        if (!cur.isEmpty()) out.add(cur.toString());
        return out;
    }

    /**
     * Atomic units: each fenced block is one; prose between fences splits on blanks.
     */
    private static List<String> units(String text) {
        List<String> out = new ArrayList<>();
        StringBuilder fence = new StringBuilder();
        List<String> prose = new ArrayList<>();
        boolean inFence = false;
        String marker = "";

        for (String line : text.split("\n", -1)) {
            if (isFence(line)) {
                String m = line.trim().substring(0, 3);
                if (!inFence) {
                    if (!prose.isEmpty()) {
                        out.add(String.join("\n", prose));
                        prose.clear();
                    }
                    inFence = true;
                    marker = m;
                    fence.setLength(0);
                    fence.append(line);
                } else if (line.trim().startsWith(marker)) {
                    fence.append('\n').append(line);
                    out.add(fence.toString());
                    fence.setLength(0);
                    inFence = false;
                } else fence.append('\n').append(line);
            } else if (inFence) {
                fence.append('\n').append(line);
            } else if (line.trim().isEmpty()) {
                if (!prose.isEmpty()) {
                    out.add(String.join("\n", prose));
                    prose.clear();
                }
            } else prose.add(line);
        }
        if (!fence.isEmpty()) out.add(fence.toString());          // unterminated: keep whole
        if (!prose.isEmpty()) out.add(String.join("\n", prose));
        out.removeIf(String::isBlank);
        return out;
    }
}
