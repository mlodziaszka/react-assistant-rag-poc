package main

import (
	"context"
	"flag"
	"fmt"
	"log"
	"os"
	"os/signal"
	"strings"

	"ragpoc/eval/internal/eval"
)

// The default probes: two names an API and two where it does not. Shows configurations split difference.
var defaultQueries = []string{
	"What does createSlice do in Redux Toolkit?",
	"How does TanStack Query cache invalidation work?",
	"How do I use useEffect cleanup?",
	"How do I create a store with Zustand?",
}

func main() {
	var (
		cachePath = flag.String("cache", "../qvec.json", "embedding cache")
		qdrantURL = flag.String("qdrant", eval.DefaultQdrant, "Qdrant base URL")
		limit     = flag.Int("limit", 3, "results to show per collection")
		width     = flag.Int("width", 34, "characters of the document key to show")
	)
	flag.Parse()

	queries := flag.Args()
	if len(queries) == 0 {
		queries = defaultQueries
	}

	if err := run(queries, *cachePath, *qdrantURL, *limit, *width); err != nil {
		log.Fatalf("compare: %v", err)
	}
}

func run(queries []string, cachePath, qdrantURL string, limit, width int) error {
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt)
	defer stop()

	embedder, err := eval.NewEmbedder(cachePath)
	if err != nil {
		return err
	}
	searcher := eval.NewSearcher(qdrantURL)

	labelWidth := 0
	for _, c := range eval.Collections {
		labelWidth = max(labelWidth, len(c.Label))
	}

	for _, query := range queries {
		vector, err := embedder.Vector(ctx, query)
		if err != nil {
			return fmt.Errorf("embed %q: %w", query, err)
		}

		fmt.Printf("\nQ: %s\n", query)
		for _, coll := range eval.Collections {
			hits, err := searcher.Search(ctx, coll.Name, vector, limit)
			if err != nil {
				return err
			}
			cells := make([]string, 0, len(hits))
			for _, h := range hits {
				cells = append(cells, fmt.Sprintf("%.4f %s", h.Score, shorten(h.NaturalKey, width)))
			}
			fmt.Printf("  %-*s  %s\n", labelWidth, coll.Label, strings.Join(cells, "  |  "))
		}
	}

	return embedder.Save()
}

// shorten drops the source prefix — every result in a row usually shares it —
// and clips what is left so the columns stay aligned.
func shorten(naturalKey string, width int) string {
	if _, rest, found := strings.Cut(naturalKey, "/"); found {
		naturalKey = rest
	}
	if len(naturalKey) <= width {
		return naturalKey
	}
	return naturalKey[:width]
}
