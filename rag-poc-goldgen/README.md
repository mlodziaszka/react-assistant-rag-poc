# Retrieval evaluation

Two commands over the four Qdrant collections built by the ingestion modules.

## compare
Shows the top results every collection returns for the same
query, side by side.

This is the eyeball tool, not the benchmark: it reads a handful of queries and
prints what each configuration ranks first. Useful for seeing why a score
moved, and thoroughly unreliable for deciding whether it moved — a single
query proved that once already. Use score for that.

Usage:

    OPENAI_API_KEY=... go run ./src/main/go/cmd/compare # eyeball tool: top hits per collection, side by side
    OPENAI_API_KEY=... go run ./src/main/go/cmd/compare -limit 5 "How do I reset a Zustand store?"

## score
Runs the golden question set against every collection and
reports recall@k and MRR, split by question type.

A question is a hit when any chunk of its target document appears in the top
k. Results are written to ranks.json as the 1-based rank of the first such
chunk, or null when the target never appears — that file is what the
significance analysis reads.

Usage:

    OPENAI_API_KEY=... go run ./src/main/go/cmd/score     # the benchmark: recall@k and MRR over the golden set
    OPENAI_API_KEY=... go run ./src/main/go/cmd/score -golden ../../golden.json -ranks ../../ranks.json

# Summary

`score` is the one to trust. `compare` shows a handful of queries and is easy to
over-read — a single query produced a conclusion the full benchmark later
overturned. Both default to `http://localhost:6333` and read `OPENAI_API_KEY`.

Question embeddings are cached (`-cache`, default `../qvec.json`), so re-scoring
an unchanged question set makes no API calls at all. The cache is ~2 MB and not
checked in; delete it and the next run rebuilds it for a fraction of a cent.

Regenerating the question set itself is a separate, more expensive step —
see `../GoldenSet.java` (~$0.30, Claude Opus 5).