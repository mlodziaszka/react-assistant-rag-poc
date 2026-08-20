package main

import (
	"context"
	"encoding/json"
	"flag"
	"fmt"
	"log"
	"os"
	"os/signal"

	"ragpoc/eval/internal/eval"
)

func main() {
	var (
		goldenPath = flag.String("golden", "../golden.json", "golden question set")
		ranksPath  = flag.String("ranks", "../ranks.json", "where to write per-question ranks")
		cachePath  = flag.String("cache", "../qvec.json", "embedding cache")
		qdrantURL  = flag.String("qdrant", eval.DefaultQdrant, "Qdrant base URL")
		k          = flag.Int("k", 10, "how many results to retrieve per query")
	)
	flag.Parse()

	if err := run(*goldenPath, *ranksPath, *cachePath, *qdrantURL, *k); err != nil {
		log.Fatalf("score: %v", err)
	}
}

func run(goldenPath, ranksPath, cachePath, qdrantURL string, k int) error {
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt)
	defer stop()

	questions, err := eval.LoadGolden(goldenPath)
	if err != nil {
		return err
	}
	embedder, err := eval.NewEmbedder(cachePath)
	if err != nil {
		return err
	}
	searcher := eval.NewSearcher(qdrantURL)

	counts := map[string]int{}
	for _, q := range questions {
		counts[q.Type]++
	}
	fmt.Printf("%d questions | %d named, %d unnamed | k=%d\n\n",
		len(questions), counts["named"], counts["unnamed"], k)

	// ranks[collection][stratum] holds one entry per question, in golden order.
	ranks := map[string]map[string][]eval.Rank{}

	for _, coll := range eval.Collections {
		byType := map[string][]eval.Rank{}
		for _, q := range questions {
			vector, err := embedder.Vector(ctx, q.Question)
			if err != nil {
				return fmt.Errorf("embed %q: %w", q.Question, err)
			}
			hits, err := searcher.Search(ctx, coll.Name, vector, k)
			if err != nil {
				return err
			}
			byType[q.Type] = append(byType[q.Type], eval.RankOf(hits, q.Target))
		}
		ranks[coll.Name] = byType
	}

	// Save the cache; embeddings already paid for.
	if err := embedder.Save(); err != nil {
		return err
	}

	report("ALL questions", ranks, []string{"named", "unnamed"})
	report("NAMED (question contains the API identifier)", ranks, []string{"named"})
	report("UNNAMED (identifier withheld)", ranks, []string{"unnamed"})

	return writeRanks(ranksPath, ranks)
}

// metrics is one row of the results table.
type metrics struct {
	r1, r3, r5, r10, mrr float64
}

func score(ranks []eval.Rank) metrics {
	if len(ranks) == 0 {
		return metrics{}
	}
	var at1, at3, at5, at10, mrr float64
	for _, r := range ranks {
		if r.HitAt(1) {
			at1++
		}
		if r.HitAt(3) {
			at3++
		}
		if r.HitAt(5) {
			at5++
		}
		if r.HitAt(10) {
			at10++
		}
		if r > 0 {
			mrr += 1 / float64(r)
		}
	}
	n := float64(len(ranks))
	return metrics{at1 / n, at3 / n, at5 / n, at10 / n, mrr / n}
}

func report(title string, ranks map[string]map[string][]eval.Rank, keys []string) {
	fmt.Printf("--- %s ---\n", title)
	fmt.Printf("%-24s%7s%7s%7s%7s%8s\n", "collection", "R@1", "R@3", "R@5", "R@10", "MRR")
	for _, coll := range eval.Collections {
		var selected []eval.Rank
		for _, key := range keys {
			selected = append(selected, ranks[coll.Name][key]...)
		}
		m := score(selected)
		fmt.Printf("%-24s%7.3f%7.3f%7.3f%7.3f%8.3f\n",
			coll.Label, m.r1, m.r3, m.r5, m.r10, m.mrr)
	}
	fmt.Println()
}

func writeRanks(path string, ranks map[string]map[string][]eval.Rank) error {
	raw, err := json.MarshalIndent(ranks, "", "  ")
	if err != nil {
		return err
	}
	if err := os.WriteFile(path, raw, 0o644); err != nil {
		return fmt.Errorf("write ranks: %w", err)
	}
	fmt.Printf("wrote per-question ranks to %s\n", path)
	return nil
}
