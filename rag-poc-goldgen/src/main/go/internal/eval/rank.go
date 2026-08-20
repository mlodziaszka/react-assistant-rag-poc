package eval

import "encoding/json"

// Rank is where the target document first appeared in a result list or 0 for a miss.
type Rank int

// HitAt reports whether the target was found within the top k.
func (r Rank) HitAt(k int) bool { return r > 0 && int(r) <= k }

// MarshalJSON it marshals to null so that ranks.json keeps "never found"
// distinct from a real position instead of coding it as some sentinel number.
func (r Rank) MarshalJSON() ([]byte, error) {
	if r == 0 {
		return []byte("null"), nil
	}
	return json.Marshal(int(r))
}
