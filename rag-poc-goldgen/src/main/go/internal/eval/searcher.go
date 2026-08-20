package eval

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"time"
)

// Searcher queries a Qdrant instance.
type Searcher struct {
	baseURL string
	client  *http.Client
}

func NewSearcher(baseURL string) *Searcher {
	return &Searcher{baseURL: baseURL, client: &http.Client{Timeout: 30 * time.Second}}
}

// Search returns the top limit points of a collection by cosine similarity, in
// rank order. No score threshold is applied: the evaluation measures ranking,
// and a threshold would silently truncate the tail it is trying to measure.
func (s *Searcher) Search(ctx context.Context, collection string, vector []float64, limit int) ([]Hit, error) {
	body, err := json.Marshal(map[string]any{
		"vector":       vector,
		"limit":        limit,
		"with_payload": true,
	})
	if err != nil {
		return nil, err
	}

	url := fmt.Sprintf("%s/collections/%s/points/search", s.baseURL, collection)
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, url, bytes.NewReader(body))
	if err != nil {
		return nil, err
	}
	req.Header.Set("Content-Type", "application/json")

	resp, err := s.client.Do(req)
	if err != nil {
		return nil, fmt.Errorf("search %s: %w", collection, err)
	}
	defer resp.Body.Close()

	payload, err := io.ReadAll(resp.Body)
	if err != nil {
		return nil, err
	}
	if resp.StatusCode != http.StatusOK {
		return nil, fmt.Errorf("search %s: HTTP %d: %s", collection, resp.StatusCode, oneLine(payload, 300))
	}

	var parsed struct {
		Result []struct {
			Score   float64 `json:"score"`
			Payload struct {
				NaturalKey string `json:"natural_key"`
			} `json:"payload"`
		} `json:"result"`
	}
	if err := json.Unmarshal(payload, &parsed); err != nil {
		return nil, fmt.Errorf("parse search response for %s: %w", collection, err)
	}

	hits := make([]Hit, 0, len(parsed.Result))
	for _, r := range parsed.Result {
		hits = append(hits, Hit{Score: r.Score, NaturalKey: r.Payload.NaturalKey})
	}
	return hits, nil
}
