# Architecture

## Overview

Phylo is a single-page ClojureScript application that renders phylogenetic trees as SVG with optional metadata overlays. It uses [UIx](https://github.com/pitch-io/uix) as a thin Clojure-idiomatic wrapper around React 19.

## Data Flow

```
┌─────────────────┐
│ Newick string   │  Plain text input (e.g. "(A:0.1,B:0.2)Root;")
└────────┬────────┘
         │ newick/parse-newick (at load time)
         ▼
┌─────────────────┐
│ Tree map        │  {:name "Root" :branch-length 0.3
│ (recursive)     │   :children [{:name "A" ...} {:name "B" ...}]}
│                 │  Held in app state under :tree
└────────┬────────┘
         │ assign-y-coords + assign-x-coords
         ▼
┌─────────────────┐
│ Positioned tree │  Same structure with :x and :y added to every node
└────────┬────────┘
         │ assign-node-ids + assign-leaf-names
         ▼
┌─────────────────┐
│ Enriched tree   │  :id, :leaf-names (set of descendant leaf names)
│                 │  precomputed on every node
└────────┬────────┘
         │ get-leaves → merge metadata from CSV
         ▼
┌─────────────────┐
│ Enriched leaves │  Leaf nodes with :metadata map from uploaded CSV
└────────┬────────┘
         │ TreeViewer component
         ▼
┌─────────────────┐
│ SVG + HTML      │  PhylogeneticTree → TreeNode (branches/labels)
│                 │  MetadataTable → MetadataColumn (values)
│                 │  MetadataGrid (AG-Grid table)
└─────────────────┘
```

## Component Hierarchy

```
app                               (app.core)
└── TreeContainer                 (app.components.viewer) Reads state, derives positioned tree
    └── TreeViewer                (app.components.viewer) Layout shell — toolbar, viewport, SVG canvas
        ├── Toolbar               (app.components.toolbar) File loaders, sliders, toggles (reads state)
        ├── StickyHeader          (app.components.metadata) Sticky HTML column header labels + scale
        ├── <svg>                 (box-select: drag to lasso leaves)
        │   ├── PixelGrid         (app.components.viewer) Debug pixel coordinate grid (conditional)
        │   ├── ScaleBar          (app.components.viewer) Solid scale bar + tick labels
        │   ├── ScaleGridlines    (app.components.viewer) Evolutionary distance gridlines (conditional)
        │   ├── PhylogeneticTree  (app.components.tree) Thin wrapper — SVG group with padding transform
        │   │   └── TreeNode      (app.components.tree) Recursive tree rendering
        │   │       ├── Branch    (app.components.tree) Horizontal + vertical line segments
        │   │       ├── <circle>  Node marker (clickable on leaves to toggle selection)
        │   │       ├── <text>    Tip label (leaves only, clickable to toggle selection)
        │   │       └── TreeNode... Child nodes (recursive)
        │   ├── MetadataTable     (app.components.metadata) Computes column offsets, wraps columns
        │   │   └── MetadataColumn  (app.components.metadata) Per-column header + data cells with borders
        │   └── FloatingLegend    (app.components.legend) Draggable color legend (conditional)
        ├── SelectionBar          (app.components.selection_bar) Selection, highlight, auto-color, and panel controls (reads state)
        └── ResizablePanel        (app.components.resizable_panel) Draggable resize handle wrapper
            └── MetadataGrid      (app.components.grid) AG-Grid table with editing, selection sync
```

## State Management

All shared state is one map in a single atom, `app.state/!state`. It is a `defonce`, so loaded trees and metadata survive shadow-cljs hot reloads.

### Declaring State

`app.state/fields` is the only place a state key is declared:

```clojure
:y-mult       {:default 30 :valid? pos-number?}
:scale-origin {:default :tips :valid? #{:tips :root}}
```

The initial state, the HTML export, and the import checks are all derived from this map, so adding a piece of state means adding one entry. See the source for the full, commented list.

### Reading and Writing

```clojure
;; read (re-renders when the state changes)
(let [{:keys [tree y-mult]} (state/use-app-state)] ...)

;; write one key
(state/set-value! :y-mult 40)
(state/update-value! :selected-ids conj "A")

;; a stable callback to pass to a child component
($ StickyHeader {:set-left-shift-px! (state/setter :left-shift-px)})
```

`set-value!` and `update-value!` throw on a key that is not in `fields`.

Changes that touch several keys are pure `state -> state` functions, applied with `swap!`:

```clojure
(swap! state/!state state/load-tree tree)
(swap! state/!state state/reroot)
```

| Transition | Effect |
|------------|--------|
| `load-tree` | Replaces the tree; clears metadata, selection, highlights, and the reference node |
| `load-metadata` | Replaces the metadata rows and columns |
| `reroot` | Re-roots on the reference node's branch, then clears the reference node |
| `ladderize` | Sorts children by clade size, then clears the reference node |

The reference node is cleared whenever the tree changes because node IDs are assigned in depth-first order, so an old ID would point at a different node.

`Toolbar`, `SelectionBar`, `TreeContainer`, and `TreeViewer` read state directly. The components below them (`PhylogeneticTree`, `MetadataTable`, `MetadataGrid`, `FloatingLegend`, etc.) are driven by props.

### Highlight Model

Phylo uses a three-layer color model:

1. **`selected-ids`** — a transient `#{set}` of leaf names currently selected via AG-Grid row checkboxes or tree leaf clicks. Selection is bidirectional: clicking a leaf toggles it in `selected-ids`, and a `use-effect` in `MetadataGrid` programmatically syncs AG-Grid checkboxes to match. A `syncing-ref` guard prevents circular updates.

2. **Auto-coloring** — when enabled, `TreeViewer` derives a `{leaf-name → CSS-color}` map from metadata using the selected field, palette, and type override. Numeric/date fields use gradients; categorical fields use distinct palettes.

3. **`highlights`** — a persistent `{leaf-name → CSS-color}` map representing committed highlight assignments. Users select leaves, pick a brush color via `SelectionBar`, and click "Assign" to stamp the current `highlight-color` onto every leaf in `selected-ids`. Manual highlights override auto-coloring when both are present.

Tree nodes render a colored circle for highlighted leaves (auto or manual) and a dashed selection ring for selected leaves. Both can be active simultaneously.

Selection shortcuts in `SelectionBar` provide explicit **Select All** and **Select None** buttons so users can bulk-update `selected-ids` without relying on the AG-Grid header controls.

### Cell Editing

All metadata columns except the ID (first) column support inline editing in the AG-Grid table. Double-click a cell to enter edit mode; press Enter to commit or Escape to cancel. Edits update `:metadata-rows`, which makes `TreeContainer` recompute the enriched tips. Both the grid and the SVG metadata overlay update in sync.

### Box Selection

Users can click and drag on the SVG background to draw a selection rectangle (lasso). Leaf nodes whose marker positions fall inside the box are added to `selected-ids`. Hold Shift to add to the existing selection instead of replacing it. The selection rectangle uses `DOMPoint.matrixTransform(getScreenCTM().inverse())` for accurate SVG coordinate conversion even when the viewport is scrolled.

### Derived State

`TreeContainer` derives everything that depends on the tree, in separately memoized stages:

1. `tree/position-tree` assigns coordinates, node IDs, and leaf-name sets. It re-runs only when `:tree` changes.
2. `tree/enrich-leaves` joins metadata onto the leaves. It re-runs when the metadata changes.
3. Distances from the reference node, when that display is on.

The positioned tree is never written back to app state. The `assign-leaf-names` step does a single bottom-up traversal attaching a `:leaf-names` set to every node, so rendering components can check descendant membership in O(1) instead of re-walking subtrees.

### Fast Refresh

The `:app` shadow-cljs build includes `uix.dev` as a preload, which integrates with `react-refresh`. Combined with the `defonce` state atom, this gives robust state preservation during development — both React component state and application data survive hot reloads.


## Standalone HTML Export

Phylo can export a fully self-contained HTML snapshot that embeds the current
app bundle, styles, and state so the viewer can be reopened offline with the
same tree, metadata, and visual settings.

### Export Pipeline

1. `Toolbar` collects all runtime scripts (`<script src=...>`) and stylesheets
   (`<link rel="stylesheet">`) from the current document. If the page is already
   an export, it also reuses inline `<script data-src>` and `<style data-href>`
   blocks so exports can be re-exported.
2. External scripts and stylesheets are fetched and inlined directly into the export,
   while inline `data-src` / `data-href` blocks are copied as-is.
3. The current app state is serialized via `state/export-state` and embedded
   into the HTML as an EDN payload in a `<script id="phylo-export-state">` tag.
4. Static assets (currently `images/logo.svg`) are fetched and embedded as data
   URLs in `window.__PHYLO_ASSET_MAP__` for offline rendering.
5. The resulting HTML file is saved as `phylo-viewer.html`.

### State Serialization

`app.state/export-state` returns a versioned map of the exportable state, and
`app.state/apply-export-state!` rehydrates it. Missing keys default safely so
older exports continue to load as the app evolves.

The tree is written as a flat vector of `[parent-index name branch-length]` rows
(`tree/tree->rows`) rather than as nested maps, because the EDN printer and reader
overflow the stack on deeply nested data. Version 1 exports stored a Newick string
instead; they are parsed on import.

### Bootstrapping on Load

`app.core/init` looks for the embedded EDN payload and applies it before the
initial render. This allows exported HTML files to restore state immediately.

### Asset Resolution

`TreeViewer` resolves the logo source using an asset map if present, so the
exported HTML does not rely on external files.

## SVG Export

The ⇩ SVG button serializes the `phylo-svg` DOM element with `XMLSerializer` and
saves it as `phylo-tree.svg` via `app.io/save-blob!`. The exported file is a
standalone SVG that can be opened in any vector graphics editor.

## PDF Export

The ⇩ PDF button renders the `phylo-svg` element into a PDF document using
[jsPDF](https://github.com/parallax/jsPDF) and
[svg2pdf.js](https://github.com/yWorks/svg2pdf.js). The document is sized to
the SVG's actual pixel dimensions (landscape or portrait depending on aspect
ratio) and saved as `phylo-tree.pdf`.

> **Password protection** — PDF encryption is not built into Phylo. If you need
> to password-protect an exported PDF, use an external tool after exporting.
> For example, with `qpdf`:
> ```bash
> qpdf --encrypt <user-pw> <owner-pw> 256 -- phylo-tree.pdf phylo-tree-protected.pdf
> ```
> macOS Preview, Adobe Acrobat, and LibreOffice can also add password protection
> via their "Save As" / "Export as PDF" dialogs.

## ArborView Import

Phylo can ingest [ArborView](https://github.com/phac-nml/ArborView) HTML exports. 
The toolbar accepts ArborView HTML, extracts the embedded Newick tree and metadata 
table, and loads them using the same parsing pipeline as regular Newick/CSV inputs.


## Layout System

The `LAYOUT` constant in `app.layout` centralizes all spacing values:

| Key | Value | Purpose |
|-----|-------|---------|
| `:svg-padding-x` | 40px | Horizontal SVG padding |
| `:svg-padding-y` | 56px | Total vertical space above tree y=0. Must be ≥ `abs(scale-bar-line-y)` + ~30 to fit scale bar labels and the reference-node label. |
| `:scale-bar-line-y` | -36px | Y-coordinate of the scale bar baseline within the padded SVG group (negative = above tree y=0). `ScaleBar` derives all tick and label y-positions from this value: minor tick top at `y-2`, major tick top at `y-4`, tick label base at `y-8`. The reference-node label is centered at `y/2` (midpoint between bar and tree). |
| `:header-height` | 36px | Metadata header bar height |
| `:label-buffer` | 150px | Space reserved for tip labels |
| `:metadata-gap` | 20px | Gap between labels and metadata columns |
| `:default-col-width` | 120px | Default metadata column width |
| `:toolbar-gap` | 20px | Toolbar control spacing |
| `:node-marker-radius` | 3px | Radius of circular SVG node markers |
| `:node-marker-fill` | `#333` | Fill color for node markers |

`ScaleBar` derives all of its vertical positions from `:scale-bar-line-y` rather than using hardcoded literals, so adjusting one constant repositions all ticks, labels, and the reference-node label together.

### Coordinate Systems

- **Tree coordinates**: Branch lengths determine x-positions; sequential integers determine y-positions for leaves
- **Scaled coordinates**: Tree coordinates × `current-x-scale` (dynamic) and × `y-mult` (user-controlled)
- **SVG coordinates**: Scaled coordinates + `svg-padding-x/y` offset

## Scale System

The scale bar, sticky header, and gridlines share the same tick calculation logic.
Ticks are computed with a minimum pixel spacing for labels and optional minor ticks
between major labels. Scale labels can be anchored to either the root or tips;
when anchored to tips, the tick positions are mirrored so the scale starts at 0
at the leaves, but the tick values stay on "nice" intervals. Internal node labels
use the same origin-aware mapping so they stay consistent with the scale.

## Specs

`app.specs` uses `clojure.spec.alpha` to describe data, and the pure functions that work on it:

- `::tree-node` — parsed tree node (recursive)
- `::positioned-node` — tree node with `:x`, `:y`, and `:id` on it and all its descendants
- `::tree-rows` — flattened tree, as stored in HTML exports
- `::parsed-metadata` — result of `csv/parse-metadata`
- `s/fdef` specs for functions such as `newick->map`, `position-tree`, `parse-date`, and `calculate-scale-unit`

Component props, setter functions, and individual state keys are deliberately not spec'd. Props are documented in component docstrings.

Functions that recurse over the tree through their own var (`count-tips`, `assign-x-coords`, etc.) have no `fdef`, because instrumenting them re-validates every subtree on each call.

### Dev-Time Instrumentation

The `app.dev-preload` namespace (loaded as a shadow-cljs preload) provides automatic dev-time validation:

1. **Expound** — Sets `s/*explain-out*` to `expound/printer` for human-readable spec error messages.
2. **Instrumentation** — Calls `stest/instrument` on all fdef'd functions at load time, so argument specs are checked on every call during development. Instrumentation is stripped from release builds.

### Custom Generators

Custom `test.check` generators for recursive and domain specs live in `src/dev/app/spec_generators.cljs` (dev-only, not on the production classpath). These provide generators for specs like `::tree-node` (depth-limited recursive trees), `::positioned-node`, `::metadata-header`, and `::metadata-row`. The generators are registered via `s/with-gen` and are automatically available to `s/exercise`, `s/gen`, and `stest/check`.

**Important:** `clojure.test.check` is only on the `:dev` and `:test` classpath aliases. Never require it from namespaces under `src/main/`.

## TSX Component Extraction (Work in Progress)

Pure rendering components are being translated from UIx (ClojureScript) into TypeScript/TSX. The rationale is twofold:

1. **Portability** — TSX components can be consumed by any React project, not just ClojureScript apps.
2. **Storybook testing** — TSX components can be rendered and tested in isolation using [Storybook](https://storybook.js.org).

**This is a work in progress.** The UIx implementations in the `app.components.*` namespaces remain the canonical versions. TSX counterparts live in `src/tsx/components/` and are compiled to `src/gen/` (gitignored build artifacts). The two implementations are kept in sync, and the ClojureScript layer can import either version.

### Design Principle

TSX components are **pure functions of their props** — they have no implicit dependencies on layout constants, or application state. All rendering parameters are threaded through from the ClojureScript layer, which remains the single source of truth for state management and layout configuration.

### Current Status

| Component | UIx (canonical) | Namespace | TSX |
|-----------|:-:|-----------|:-:|
| `Branch` | ✓ | `app.components.tree` | ✓ |
| `TreeNode` | ✓ | `app.components.tree` | ✓ |
| `PixelGrid` | ✓ | `app.components.viewer` | ✓ |
| `ScaleGridlines` | ✓ | `app.components.viewer` | — |
| `PhylogeneticTree` | ✓ (thin SVG wrapper) | `app.components.tree` | — |
| `MetadataColumn` | ✓ | `app.components.metadata` | — |
| `MetadataTable` | ✓ | `app.components.metadata` | — |
| `StickyHeader` | ✓ | `app.components.metadata` | — |
| `Toolbar` | ✓ (stateful) | `app.components.toolbar` | — (stays in CLJS) |
| `SelectionBar` | ✓ (stateful) | `app.components.selection_bar` | — (stays in CLJS) |
| `MetadataGrid` | ✓ (stateful) | `app.components.grid` | — (stays in CLJS) |
| `ResizablePanel` | ✓ (stateful) | `app.components.resizable_panel` | — (stays in CLJS) |
| `TreeViewer` | ✓ (layout shell) | `app.components.viewer` | — (stays in CLJS) |
| `TreeContainer` | ✓ (derives data from state) | `app.components.viewer` | — (stays in CLJS) |

### Build Pipeline

```
src/tsx/          TSX source files (version-controlled)
    └── components/
        ├── types.ts        Shared interfaces (PositionedNode, etc.)
        ├── Branch.tsx      SVG branch lines
        └── TreeNode.tsx    Recursive tree node renderer
        ↓ npm run tsx:build (tsc)
src/gen/          Compiled JS + .d.ts (gitignored)
    └── components/
        ├── Branch.js
        ├── TreeNode.js
        └── ...
```

shadow-cljs picks up the compiled JS from `src/gen/` (on the classpath). To import from ClojureScript:

```clojure
(:require ["/components/Branch" :refer (Branch)])
```

UIx's `$` macro auto-converts kebab-case props to camelCase for non-UIx components, so `:parent-x` becomes `parentX` — matching the TSX interfaces.

## Namespaces

| Namespace | Purpose |
|-----------|---------|
| `app.core` | Thin app shell — mounts root component, provides `init` / `re-render` entry points |
| `app.state` | The state atom, `fields` declarations, `use-app-state` hook, transitions, export/import |
| `app.layout` | `LAYOUT` constant and `compute-col-gaps` — spacing, padding, marker sizes used across all component namespaces |
| `app.tree` | Pure tree layout functions (`position-tree`, `enrich-leaves`, `reroot-on-branch`, `ladderize`, `leaves-in-rect`, etc.) |
| `app.newick` | Recursive descent Newick parser |
| `app.csv` | CSV/TSV parsing with column metadata and data type detection |
| `app.date` | Date parsing helpers (normalize to YYYY-MM-DD, convert to epoch ms) |
| `app.color` | Color palette helpers, gradient/legend builders, `build-color-map`, `build-legend-sections` |
| `app.scale` | Scale tick calculation, origin-aware label formatting, shared by viewer, metadata header, and gridlines |
| `app.util` | Small shared helpers (`client->svg`, `clamp`) |
| `app.io` | Browser file I/O utilities (`save-blob!`, `read-file!`) used by export and toolbar |
| `app.specs` | Spec definitions for data structures & functions |
| `app.components.tree` | `Branch`, `TreeNode`, `PhylogeneticTree` — SVG tree rendering |
| `app.components.metadata` | `StickyHeader`, `MetadataColumn`, `MetadataTable` — SVG metadata overlay |
| `app.components.toolbar` | `Toolbar` — user controls for file loading, zoom, display toggles |
| `app.components.viewer` | `TreeContainer`, `TreeViewer`, `ScaleGridlines`, `ScaleBar`, `PixelGrid` — top-level composition |
| `app.components.grid` | `MetadataGrid` — AG-Grid table with bidirectional selection sync |
| `app.components.selection_bar` | `SelectionBar` — highlight color picker and assign/clear actions |
| `app.components.legend` | `ColorLegend` — color legend display for auto-coloring |
| `app.components.resizable_panel` | `ResizablePanel` — draggable-resize wrapper for bottom panel |
| `app.export.html` | Standalone HTML export pipeline |
| `app.export.svg` | Standalone SVG export helper |
| `app.export.pdf` | PDF export using jsPDF + svg2pdf.js |
| `app.import.arborview` | ArborView HTML import parser |
| `app.import.nextstrain` | Nextstrain JSON import parser |
