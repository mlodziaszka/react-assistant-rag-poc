// Command docsdownloader clones the React-ecosystem documentation repos,
// copies the markdown/MDX files of interest into <dest>, and writes a
// metadata.json describing every copied file plus the per-source config the
// corpus builder needs (framework, canonical URL, commit) so nothing is lost
// once files leave their repos.
//
// Usage:
//
//	docsdownloader <dest>
//	docsdownloader <dest> zustand tanstack-query   # subset by key
//
// Requires git on PATH.
package main

import (
	"encoding/json"
	"fmt"
	"io"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"strings"
	"time"
)

type Source struct {
	Key        string `json:"key"`
	Framework  string `json:"framework"`
	Repo       string `json:"repo"`
	DocsSubdir string `json:"docs_subdir"`
	URLBase    string `json:"url_base"`
	Include    string `json:"include_re,omitempty"` // keep files whose relpath matches
	Exclude    string `json:"exclude_re,omitempty"` // drop files whose relpath matches
	Commit     string `json:"commit"`
	FileCount  int    `json:"file_count"`
}

var sources = []Source{
	{Key: "react", Framework: "React", Repo: "https://github.com/reactjs/react.dev.git",
		DocsSubdir: "src/content", URLBase: "https://react.dev", Exclude: `^(blog|community)/`},
	{Key: "react-native", Framework: "React Native", Repo: "https://github.com/facebook/react-native-website.git",
		DocsSubdir: "docs", URLBase: "https://reactnative.dev/docs"},
	{Key: "react-redux", Framework: "React Redux", Repo: "https://github.com/reduxjs/react-redux.git",
		DocsSubdir: "docs", URLBase: "https://react-redux.js.org"},
	{Key: "zustand", Framework: "Zustand", Repo: "https://github.com/pmndrs/zustand.git",
		DocsSubdir: "docs", URLBase: "https://zustand.docs.pmnd.rs"},
	{Key: "tanstack-query", Framework: "TanStack Query", Repo: "https://github.com/TanStack/query.git",
		DocsSubdir: "docs", URLBase: "https://tanstack.com/query/latest/docs",
		Include: `^(framework/react/|reference/|eslint/|community-resources)`},
	{Key: "react-router", Framework: "React Router", Repo: "https://github.com/remix-run/react-router.git",
		DocsSubdir: "docs", URLBase: "https://reactrouter.com"},
	{Key: "redux-toolkit", Framework: "Redux Toolkit", Repo: "https://github.com/reduxjs/redux-toolkit.git",
		DocsSubdir: "docs", URLBase: "https://redux-toolkit.js.org"},
}

var docExt = map[string]bool{".md": true, ".mdx": true, ".markdown": true}

func main() {
	args := os.Args[1:]
	if len(args) == 0 {
		fmt.Fprintln(os.Stderr, "usage: docsdownloader <dest> [source-key ...]")
		os.Exit(2)
	}
	dest := args[0]
	selected := pick(args[1:])
	if err := os.MkdirAll(dest, 0o755); err != nil {
		fatal(err)
	}
	work := filepath.Join(dest, ".repos")

	meta := struct {
		GeneratedAt string   `json:"generated_at"`
		DestDir     string   `json:"dest_dir"`
		Sources     []Source `json:"sources"`
	}{GeneratedAt: time.Now().UTC().Format(time.RFC3339), DestDir: dest}

	var globalCnt = 0
	for _, s := range selected {
		fmt.Printf("[clone] %s\n", s.Key)
		repo := filepath.Join(work, s.Key)
		commit, err := clone(s, repo)
		if err != nil {
			fatal(fmt.Errorf("%s: %w", s.Key, err))
		}
		filesCnt, err := copyDocs(s, repo, dest)
		if err != nil {
			fatal(fmt.Errorf("%s: %w", s.Key, err))
		}
		s.Commit, s.FileCount = commit, filesCnt
		meta.Sources = append(meta.Sources, s)
		//meta.Files = append(meta.Files, files...)
		fmt.Printf("[done]  %s: %d files @ %.8s\n", s.Key, filesCnt, commit)
		globalCnt += filesCnt
	}

	if err := writeJSON(filepath.Join(dest, "metadata.json"), meta); err != nil {
		fatal(err)
	}
	os.RemoveAll(work)
	fmt.Printf("\nwrote %d files from %d sources -> %s/metadata.json\n",
		globalCnt, len(meta.Sources), dest)
}

// pick selects sources by key, or all of them when no keys are given.
func pick(keys []string) []Source {
	if len(keys) == 0 {
		return sources
	}
	want := map[string]bool{}
	for _, k := range keys {
		want[k] = true
	}
	var out []Source
	for _, s := range sources {
		if want[s.Key] {
			out = append(out, s)
			delete(want, s.Key)
		}
	}
	for k := range want {
		fatal(fmt.Errorf("unknown source key: %s", k))
	}
	return out
}

// clone sparse-checks-out only the docs subdir and returns the HEAD sha.
func clone(s Source, repo string) (string, error) {
	if _, err := os.Stat(filepath.Join(repo, ".git")); err != nil {
		for _, a := range [][]string{
			{"clone", "--depth", "1", "--filter=blob:none", "--no-checkout", s.Repo, "."},
			{"sparse-checkout", "init", "--cone"},
			{"sparse-checkout", "set", s.DocsSubdir},
			{"checkout"},
		} {
			if err := git(repo, a...); err != nil {
				return "", err
			}
		}
	}
	out, err := exec.Command("git", "-C", repo, "rev-parse", "HEAD").Output()
	return strings.TrimSpace(string(out)), err
}

// copyDocs copies filtered docs to <dest>/<key>/<rel> and returns their metadata.
func copyDocs(s Source, repo, dest string) (int, error) {
	var inc, exc *regexp.Regexp
	if s.Include != "" {
		inc = regexp.MustCompile(s.Include)
	}
	if s.Exclude != "" {
		exc = regexp.MustCompile(s.Exclude)
	}
	root := filepath.Join(repo, filepath.FromSlash(s.DocsSubdir))
	var cnt = 0
	err := filepath.Walk(root, func(path string, info os.FileInfo, err error) error {
		if err != nil || info.IsDir() || !docExt[strings.ToLower(filepath.Ext(path))] {
			return err
		}
		rel, _ := filepath.Rel(root, path)
		rel = filepath.ToSlash(rel)
		if (inc != nil && !inc.MatchString(rel)) || (exc != nil && exc.MatchString(rel)) {
			return nil
		}
		dst := filepath.Join(dest, s.Key, filepath.FromSlash(rel))
		if err := os.MkdirAll(filepath.Dir(dst), 0o755); err != nil {
			return err
		}
		if err := copyFile(path, dst); err != nil {
			return err
		}
		cnt++
		return nil
	})
	return cnt, err
}

func git(dir string, args ...string) error {
	if err := os.MkdirAll(dir, 0o755); err != nil {
		return err
	}
	cmd := exec.Command("git", args...)
	cmd.Dir = dir
	if out, err := cmd.CombinedOutput(); err != nil {
		return fmt.Errorf("git %s: %v: %s", strings.Join(args, " "), err, strings.TrimSpace(string(out)))
	}
	return nil
}

func copyFile(src, dst string) error {
	in, err := os.Open(src)
	if err != nil {
		return err
	}
	defer in.Close()
	out, err := os.Create(dst)
	if err != nil {
		return err
	}
	if _, err := io.Copy(out, in); err != nil {
		out.Close()
		return err
	}
	return out.Close()
}

func writeJSON(path string, v any) error {
	f, err := os.Create(path)
	if err != nil {
		return err
	}
	defer f.Close()
	enc := json.NewEncoder(f)
	enc.SetIndent("", "  ")
	enc.SetEscapeHTML(false)
	return enc.Encode(v)
}

func fatal(err error) {
	fmt.Fprintln(os.Stderr, "error:", err)
	os.Exit(1)
}
