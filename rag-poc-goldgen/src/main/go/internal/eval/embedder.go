package eval

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"time"
)

// Embedder turns text into vectors, caching every result on disk so that
// re-scoring an unchanged question set costs nothing.
type Embedder struct {
	apiKey    string
	cachePath string
	cache     map[string][]float64
	dirty     bool
	client    *http.Client
}

// NewEmbedder loads the cache at cachePath if it exists. The API key comes from
// OPENAI_API_KEY, and is only required if something actually needs embedding.
func NewEmbedder(cachePath string) (*Embedder, error) {
	e := &Embedder{
		apiKey:    os.Getenv("OPENAI_API_KEY"),
		cachePath: cachePath,
		cache:     map[string][]float64{},
		client:    &http.Client{Timeout: 60 * time.Second},
	}
	raw, err := os.ReadFile(cachePath)
	switch {
	case errors.Is(err, os.ErrNotExist):
		return e, nil
	case err != nil:
		return nil, fmt.Errorf("read embedding cache: %w", err)
	case len(raw) == 0:
		// An empty file is a cache that was never written, not a corrupt one.
		return e, nil
	}
	if err := json.Unmarshal(raw, &e.cache); err != nil {
		return nil, fmt.Errorf("parse embedding cache %s: %w", cachePath, err)
	}
	return e, nil
}

// Vector returns the embedding for text, calling the API only on a cache miss.
func (e *Embedder) Vector(ctx context.Context, text string) ([]float64, error) {
	if v, ok := e.cache[text]; ok {
		return v, nil
	}
	if e.apiKey == "" {
		return nil, errors.New("OPENAI_API_KEY is not set, and this text is not in the embedding cache")
	}
	v, err := e.fetch(ctx, text)
	if err != nil {
		return nil, err
	}
	e.cache[text] = v
	e.dirty = true
	return v, nil
}

// fetch embeds one string, retrying rate limits and server errors. The question
// set is small enough that the account's token-per-minute limit is never the
// problem here — the ingestion job is what trips that — so this exists only to
// ride out a transient failure mid-run rather than lose the whole scoring pass.
func (e *Embedder) fetch(ctx context.Context, text string) ([]float64, error) {
	var lastErr error
	backoff := time.Second

	for attempt := range maxEmbedRetries {
		if attempt > 0 {
			select {
			case <-ctx.Done():
				return nil, ctx.Err()
			case <-time.After(backoff):
			}
			backoff *= 2
		}

		vector, err := e.embedOnce(ctx, text)
		if err == nil {
			return vector, nil
		}
		if _, ok := errors.AsType[retryable](err); !ok {
			return nil, err
		}
		lastErr = err
	}
	return nil, fmt.Errorf("embeddings failed after %d attempts: %w", maxEmbedRetries, lastErr)
}

func (e *Embedder) embedOnce(ctx context.Context, text string) ([]float64, error) {
	body, err := json.Marshal(map[string]any{"model": EmbeddingModel, "input": text})
	if err != nil {
		return nil, err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, embeddingsURL, bytes.NewReader(body))
	if err != nil {
		return nil, err
	}
	req.Header.Set("Authorization", "Bearer "+e.apiKey)
	req.Header.Set("Content-Type", "application/json")

	resp, err := e.client.Do(req)
	if err != nil {
		return nil, retryable{err}
	}
	defer resp.Body.Close()

	payload, err := io.ReadAll(resp.Body)
	if err != nil {
		return nil, retryable{err}
	}
	if resp.StatusCode != http.StatusOK {
		status := fmt.Errorf("embeddings HTTP %d: %s", resp.StatusCode, oneLine(payload, 300))
		if resp.StatusCode == http.StatusTooManyRequests || resp.StatusCode >= 500 {
			return nil, retryable{status}
		}
		return nil, status
	}

	var parsed EmbeddingResponse
	if err := json.Unmarshal(payload, &parsed); err != nil {
		return nil, fmt.Errorf("parse embeddings response: %w", err)
	}
	if len(parsed.Data) == 0 {
		return nil, errors.New("embeddings response contained no vectors")
	}
	return parsed.Data[0].Embedding, nil
}

// Save writes the cache back to disk if anything new was embedded.
func (e *Embedder) Save() error {
	if !e.dirty {
		return nil
	}
	raw, err := json.Marshal(e.cache)
	if err != nil {
		return err
	}
	if err := os.WriteFile(e.cachePath, raw, 0o644); err != nil {
		return fmt.Errorf("write embedding cache: %w", err)
	}
	e.dirty = false
	return nil
}
