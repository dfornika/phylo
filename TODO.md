# TODO — Upcoming Iterations

Planning notes for future work sessions on Phylo.
Last updated: 2026-02-12
---

## In Progress

---

## Backlog
- [ ] Better auto-detection of metadata field widths, and per-column custom spacing adjustment
- [ ] Exclude metadata fields from SVG metadata table (toggle column visibility)
- [ ] Storybook-based UI Component testing
- [ ] Investigate use of `uix/use-memo` more extensively to improve performance on larger trees
- [ ] Investigate using [chroma.js](https://github.com/gka/chroma.js) or similar library form more flexible color palettes.
- [ ] Show a user-facing warning when Nextstrain JSON parsing fails
  - Use the {:error :invalid-json} return from nextstrain/parse-nextstrain-json
  - Keep console warning for developer visibility
  - UI could be a small inline message near the Nextstrain import control or a toast
- [ ] Allow users to "merge/join" additional metadata from multiple files, joining on sample ID (or 
custom field?), if other metadata has already been loaded.
- [ ] Allow user to collapse subtrees. Metadata table should also collapse those rows, showing
only the subtree root node as a summary row. If any metadata fields have constant values across all
collapsed rows, that value should be shown. Otherwise a placeholder like (mixed) (possibly 
with a tooltip summary?).
- [ ] Add a "genotype matrix" UI component that can be displayed instead of (or alongside?) the
metadata table. Loci/alleles are represented by colored boxes.
- [ ] Auto-detect if tree is "ultrameric" or not, choose initial setting for whether to put origin
of scale at root or tips based on auto-detection (origin at tips for ultrameric, root otherwise). 

---

## Completed

- [x] PR #1 — Docstrings, specs, tests, Codox docs (`refactor` branch)
- [x] PR #2 — State management refactor, Newick loading, hot-reload (`state-management` branch)
- [x] PR #3 — Node markers, `prepare-tree` refactor, GitHub Actions docs workflow (`update` branch)
  - Circular markers on all leaf nodes; optional markers on internal nodes via checkbox
  - Extracted `prepare-tree` function; `TreeContainer` bridges context → props; `PhylogeneticTree` is now a pure renderer
  - `.github/workflows/docs.yml` — Codox → GitHub Pages (needs Pages enabled in repo settings)
- [x] PR #4 — GitHub Actions test workflow (`test-workflow` branch)
  - `.github/workflows/test.yml` — runs on push to main + PRs
  - Test badge in README
- [x] Self-contained HTML Export
- [x] CSV export from Metadata Grid (download grid contents)
- [x] Select sub-trees by clicking interior tree nodes
- [x] Palette-based node coloring by metadata value (select column, auto-assign colors)
- [x] Add floating legend to indicate what each color represents. Auto-populate for auto-colors.
Allow users to enter labels for custom colors.
- [x] Add left-side horizontal shift handle for tree/header alignment
- [x] Allow user to control spacing between tree and metadata table
- [x] Refactor newick string parsing out of TreeContainer (app state holds the parsed tree)
