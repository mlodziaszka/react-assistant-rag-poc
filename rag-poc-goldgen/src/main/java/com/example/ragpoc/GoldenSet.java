package com.example.ragpoc;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.TextBlock;
import com.example.ragpoc.corpus.DocsCorpusReader;
import com.example.ragpoc.corpus.MarkdownClean;
import com.example.ragpoc.corpus.dto.MyDocument;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Generates a golden question set from document CONTENT.
 * <p>
 * The model never sees a file path, natural key or source directory — only the
 * prose. That matters: the config under test embeds repo_path, so a question set
 * written with filenames in view would hand it the answer.
 * <p>
 * Two questions per document, to separate the effect we are actually chasing:
 *   named   — mentions the specific API/hook/option by name
 *   unnamed — describes the task, never naming that identifier
 */
public class GoldenSet {

    static final ObjectMapper M = new ObjectMapper();

    static void main(String[] args) throws Exception {
        Path corpus = Path.of(args[0]);
        int perSource = Integer.parseInt(args[1]);
        Path out = Path.of(args[2]);

        List<MyDocument> docs = new DocsCorpusReader(corpus).read();

        // Deterministic stratified sample: group by source, sort by natural key,
        // take an evenly spaced slice so the pick does not depend on walk order.
        Map<String, List<MyDocument>> bySource = new TreeMap<>();
        for (MyDocument d : docs) {
            bySource.computeIfAbsent((String) d.metadata().get("source"), k -> new ArrayList<>()).add(d);
        }
        List<MyDocument> sample = new ArrayList<>();
        for (var e : bySource.entrySet()) {
            List<MyDocument> list = new ArrayList<>(e.getValue());
            list.sort(Comparator.comparing(d -> (String) d.metadata().get("natural_key")));
            list.removeIf(d -> MarkdownClean.stripFrontmatterAndMdx(d.text()).length() < 1500);
            int n = Math.min(perSource, list.size());
            for (int i = 0; i < n; i++) {
                sample.add(list.get((int) ((long) i * list.size() / n)));
            }
        }
        System.out.printf("sampled %d documents across %d sources%n", sample.size(), bySource.size());

        AnthropicClient client = AnthropicOkHttpClient.fromEnv();
        ArrayNode golden = M.createArrayNode();
        int failed = 0;

        for (MyDocument d : sample) {
            String nk = (String) d.metadata().get("natural_key");
            String framework = (String) d.metadata().get("framework");
            String body = MarkdownClean.stripFrontmatterAndMdx(d.text());
            String excerpt = body.substring(0, Math.min(6000, body.length()));

            try {
                JsonNode qs = ask(client, framework, excerpt);
                for (String type : List.of("named", "unnamed")) {
                    String q = qs.path(type).asText("").trim();
                    if (q.isEmpty()) continue;
                    ObjectNode row = M.createObjectNode();
                    row.put("question", q);
                    row.put("type", type);
                    row.put("target", nk);
                    row.put("source", (String) d.metadata().get("source"));
                    golden.add(row);
                }
                System.out.printf("  ok   %-58s %s%n", nk, qs.path("named").asText("").substring(0, Math.min(46, qs.path("named").asText("").length())));
            } catch (Exception ex) {
                failed++;
                System.out.printf("  FAIL %-58s %s%n", nk, ex.getMessage());
            }
        }

        Files.writeString(out, M.writerWithDefaultPrettyPrinter().writeValueAsString(golden));
        System.out.printf("%nwrote %d questions to %s (%d documents failed)%n", golden.size(), out, failed);
    }

    static JsonNode ask(AnthropicClient client, String framework, String excerpt) throws Exception {
        String system = """
                You write evaluation questions for a documentation retrieval benchmark.

                Given an excerpt from the %s documentation, write exactly two questions
                that this excerpt answers and that a developer would plausibly type:

                  "named"   - names the specific API, hook, function, component or option
                              the excerpt documents.
                  "unnamed" - describes the same problem WITHOUT naming that identifier.
                              Use only ordinary descriptive language.

                Rules:
                  - Mention the library name (%s) in both, so the question is unambiguous
                    across libraries.
                  - Never mention file names, file paths, directories or URLs.
                  - Each question must be answerable from this excerpt alone.
                  - One sentence each, no preamble.

                Reply with raw JSON only: {"named": "...", "unnamed": "..."}
                """.formatted(framework, framework);

        MessageCreateParams params = MessageCreateParams.builder()
                .model("claude-opus-5")
                .maxTokens(2000L)
                .system(system)
                .addUserMessage(excerpt)
                .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.LOW).build())
                .build();

        Message response = client.messages().create(params);
        if (response.stopReason().map(Object::toString).orElse("").toLowerCase().contains("refusal")) {
            throw new IllegalStateException("refused");
        }
        String text = response.content().stream()
                .flatMap(b -> b.text().stream())
                .map(TextBlock::text)
                .reduce("", String::concat)
                .trim();
        if (text.startsWith("```")) {
            text = text.replaceAll("^```[a-zA-Z]*\\s*", "").replaceAll("```\\s*$", "").trim();
        }
        return M.readTree(text);
    }
}
