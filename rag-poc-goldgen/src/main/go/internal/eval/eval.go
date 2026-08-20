package eval

import (
	"encoding/json"
	"fmt"
	"os"
	"strings"
)

const (
	EmbeddingModel  = "text-embedding-3-small"
	embeddingsURL   = "https://api.openai.com/v1/embeddings"
	DefaultQdrant   = "http://localhost:6333"
	maxEmbedRetries = 6
)

// Collection is one Qdrant collection under test, with the label used in output.
type Collection struct {
	Name  string
	Label string
}

// Question is one row of the golden set. Target is the natural key of the
// document that answers it; a retrieval counts as a hit when any chunk of that
// document comes back.
type Question struct {
	Question string `json:"question"`
	Type     string `json:"type"`
	Target   string `json:"target"`
	Source   string `json:"source"`
}

// Hit is one search result, carrying the fields the evaluation reads.
type Hit struct {
	Score      float64
	NaturalKey string
}

// retryable marks the failures worth trying again: a rate limit, a server
// error, or a connection that never completed.
type retryable struct{ error }

// Collections are the four configurations being compared. They hold identical
// chunks and differ only in which metadata was prepended to the chunk text
// before embedding.
var Collections = []Collection{
	{Name: "spring-ai-react-docs-bak1", Label: "spring: all metadata"},
	{Name: "spring-ai-react-docs-bak2", Label: "spring: natural_key"},
	{Name: "spring-ai-react-docs", Label: "spring: repo_path"},
	{Name: "langchain4j-react-docs", Label: "lc4j:   text only"},
}

type EmbeddingResponse struct {
	Data []struct {
		Embedding []float64 `json:"embedding"`
	} `json:"data"`
}

// LoadGolden reads a golden set written by the GoldenSet generator.
func LoadGolden(path string) ([]Question, error) {
	raw, err := os.ReadFile(path)
	if err != nil {
		return nil, fmt.Errorf("read golden set: %w", err)
	}
	var qs []Question
	if err := json.Unmarshal(raw, &qs); err != nil {
		return nil, fmt.Errorf("parse golden set %s: %w", path, err)
	}
	if len(qs) == 0 {
		return nil, fmt.Errorf("golden set %s is empty", path)
	}
	return qs, nil
}

// RankOf finds the first chunk belonging to target.
func RankOf(hits []Hit, target string) Rank {
	for i, h := range hits {
		if h.NaturalKey == target {
			return Rank(i + 1)
		}
	}
	return 0
}

// oneLine collapses an API error body onto a single clipped line, so a failure
// reads as one log entry rather than ten lines of pretty-printed JSON.
func oneLine(b []byte, n int) string {
	s := strings.Join(strings.Fields(string(b)), " ")
	if len(s) <= n {
		return s
	}
	return s[:n] + "…"
}
