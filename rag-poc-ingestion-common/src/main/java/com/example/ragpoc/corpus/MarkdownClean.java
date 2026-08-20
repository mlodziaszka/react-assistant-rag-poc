package com.example.ragpoc.corpus;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MarkdownClean {

    private static final Pattern FRONTMATTER =
            Pattern.compile("^---\\n(.*?)\\n---\\n", Pattern.DOTALL);
    private static final Pattern IMPORT_EXPORT =
            Pattern.compile("^(import|export)\\s.+$");
    private static final Pattern MDX_TAG = Pattern.compile(
            "</?(Intro|DeepDive|Pitfall|Note|Canary|Wip|Sandpack|ConsoleBlock|"
                    + "Recap|YouWillLearn|Challenges|Solution|Hint|Expandable|TeamMember|"
                    + "Illustration|IllustrationBlock|Diagram|CodeStep|HomepageHero|Blockquote)"
                    + "[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern HTML_COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern FENCE = Pattern.compile("^\\s*(`{3,}|~{3,})");
    private static final Pattern BLANKS = Pattern.compile("\\n{3,}");

    private MarkdownClean() {}

    public static String stripFrontmatterAndMdx(String raw) {
        String body = FRONTMATTER.matcher(raw).replaceFirst("");
        body = HTML_COMMENT.matcher(body).replaceAll("");

        StringBuilder out = new StringBuilder();
        boolean inFence = false;
        String marker = "";
        for (String line : body.split("\n", -1)) {
            Matcher f = FENCE.matcher(line);
            if (f.find()) {
                String m = line.trim().substring(0, 3);
                if (!inFence) { inFence = true; marker = m; }
                else if (line.trim().startsWith(marker)) inFence = false;
                out.append(line).append('\n');
                continue;
            }
            if (inFence) { out.append(line).append('\n'); continue; }
            if (IMPORT_EXPORT.matcher(line).matches()) continue;
            out.append(MDX_TAG.matcher(line).replaceAll("")).append('\n');
        }
        // Source file ended inside a fence (malformed upstream docs, e.g. RTK's
        // code-generation.mdx). Close it so downstream chunks stay balanced.
        if (inFence) out.append(marker).append('\n');

        String text = BLANKS.matcher(out.toString()).replaceAll("\n\n");
        return text.strip();
    }
}
