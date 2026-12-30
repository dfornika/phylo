(ns app.specs
  "Specs for Phylo's core data structures and pure functions.

  Scope: spec describes *data* here, meaning trees and metadata, plus
  `fdef`s for pure functions that take or return that data. Component
  props, setter functions, and individual app state keys are not
  spec'd; props are documented in component docstrings, and state keys
  are declared in [[app.state/fields]].

  Where the specs are used:
  - `app.dev-preload` instruments every `fdef` during development
  - `app.generative-test` runs `stest/check` against them
  - `app.state` checks `::tree-rows` when opening a saved session

  Tree functions that recurse through their own var or are called once
  per tip (e.g. `count-tips`, `assign-x-coords`, `distance-between`)
  deliberately have no `fdef`: instrumenting them re-validates whole
  subtrees on every call. They are covered by `::positioned-node` on
  `position-tree` and by the tests.

  Custom generators live in `app.spec-generators` (under `src/dev/`) so
  that `test.check` is not required on the production classpath."
  (:require [cljs.spec.alpha :as s]))

;; ===== Numbers =====

(s/def ::pos-number (s/and number? pos?))
(s/def ::real (s/and number? #(not (js/isNaN %))))

;; ===== Trees =====

(s/def ::name (s/nilable string?))
(s/def ::branch-length (s/nilable ::real))
(s/def ::children (s/coll-of ::tree-node :kind vector?))

;; A parsed tree, as returned by the importers and held in app state.
(s/def ::tree-node
  (s/keys :req-un [::name ::branch-length ::children]))

(s/def ::x ::real)
(s/def ::y ::real)
(s/def ::id nat-int?)
(s/def ::leaf-names (s/coll-of string? :kind set?))

;; Same `:children` key as `::tree-node`, but every child is positioned too.
(s/def :app.specs.positioned/children
  (s/coll-of ::positioned-node :kind vector?))

;; A node after `app.tree/position-tree`.
(s/def ::positioned-node
  (s/keys :req-un [::name ::branch-length :app.specs.positioned/children
                   ::x ::y ::id]
          :opt-un [::leaf-names]))

(s/def ::tree ::positioned-node)
(s/def ::tips (s/coll-of ::positioned-node))
(s/def ::max-depth (s/and ::real #(not (neg? %))))

(s/def ::positioned-tree
  (s/keys :req-un [::tree ::tips ::max-depth]))

;; A tree flattened by `app.tree/tree->rows`: the root row first, then
;; every other row pointing back at an earlier one.
(s/def ::tree-rows
  (s/and (s/coll-of (s/tuple (s/nilable nat-int?) ::name ::branch-length)
                    :kind vector? :min-count 1)
         (fn [[[root-parent] & more]]
           (and (nil? root-parent)
                (every? true? (map-indexed (fn [i [parent]]
                                             (and (some? parent) (<= parent i)))
                                           more))))))

;; Bounding rectangle for lasso selection
(s/def ::min-x ::real)
(s/def ::max-x ::real)
(s/def ::min-y ::real)
(s/def ::max-y ::real)

;; ===== Metadata =====

(s/def ::key keyword?)
(s/def ::label string?)
(s/def ::width ::pos-number)
(s/def ::spacing (s/and number? #(not (neg? %))))
(s/def ::column-type #{:date :numeric :string})

(s/def ::metadata-header
  (s/keys :req-un [::key ::label ::width]
          :opt-un [::column-type ::spacing]))

(s/def ::metadata-row
  (s/map-of keyword? string?))

(s/def ::headers (s/coll-of ::metadata-header))
(s/def ::data (s/coll-of ::metadata-row))

(s/def ::parsed-metadata
  (s/keys :req-un [::headers ::data]))

;; ===== Function Specs =====

;; ----- Newick -----

(s/fdef app.newick/newick->map
  :args (s/cat :s (s/nilable string?))
  :ret  (s/nilable ::tree-node))

(s/fdef app.newick/parse-newick
  :args (s/cat :s (s/nilable string?))
  :ret  (s/nilable ::tree-node))

(s/fdef app.newick/map->newick
  :args (s/cat :node ::tree-node)
  :ret  string?)

;; ----- Imports -----

(s/def :app.specs.import/tree ::tree-node)
(s/def ::error keyword?)

(s/fdef app.import.nextstrain/parse-nextstrain-json
  :args (s/cat :json-str (s/nilable string?))
  :ret  (s/nilable (s/or :success (s/keys :req-un [:app.specs.import/tree])
                         :error   (s/keys :req-un [::error]))))

(s/def ::newick-str string?)
(s/def ::metadata-raw string?)

(s/fdef app.import.arborview/parse-arborview-html
  :args (s/cat :html (s/nilable string?))
  :ret  (s/nilable (s/keys :opt-un [::newick-str ::metadata-raw])))

;; ----- CSV -----

(s/fdef app.csv/parse-csv
  :args (s/cat :content string?)
  :ret  (s/coll-of ::metadata-row))

(s/fdef app.csv/parse-metadata
  :args (s/cat :content string?
               :default-col-width (s/? number?))
  :ret  ::parsed-metadata)

(s/fdef app.csv/detect-column-type
  :args (s/cat :values (s/coll-of (s/nilable string?)))
  :ret  ::column-type)

(s/fdef app.csv/metadata->csv
  :args (s/cat :active-cols (s/coll-of ::metadata-header)
               :rows (s/coll-of ::metadata-row))
  :ret  string?)

;; ----- Date -----

(s/fdef app.date/parse-date
  :args (s/cat :s (s/nilable string?))
  :ret  (s/nilable string?))

(s/fdef app.date/parse-date-ms
  :args (s/cat :s (s/nilable string?))
  :ret  (s/nilable number?))

;; ----- Tree -----

(s/fdef app.tree/position-tree
  :args (s/cat :parsed-tree ::tree-node)
  :ret  ::positioned-tree)

(s/fdef app.tree/enrich-leaves
  :args (s/cat :tips ::tips
               :metadata-rows (s/coll-of ::metadata-row)
               :active-cols (s/coll-of ::metadata-header))
  :ret  ::tips)

(s/fdef app.tree/reroot-on-branch
  :args (s/cat :tree (s/and ::tree-node (s/keys :req-un [::id]))
               :target-id nat-int?)
  :ret  (s/nilable ::tree-node))

(s/fdef app.tree/tree->rows
  :args (s/cat :root ::tree-node)
  :ret  ::tree-rows)

(s/fdef app.tree/rows->tree
  :args (s/cat :rows ::tree-rows)
  :ret  ::tree-node)

(s/fdef app.tree/leaves-in-rect
  :args (s/cat :tips ::tips
               :rect (s/keys :req-un [::min-x ::max-x ::min-y ::max-y])
               :x-scale number?
               :y-mult number?
               :pad-x number?
               :pad-y number?
               :left-shift number?)
  :ret  (s/coll-of string? :kind set?))

;; ----- Scale -----

(s/def ::x-scale ::pos-number)
(s/def ::origin #{:tips :root})
(s/def ::major-ticks (s/coll-of number?))
(s/def ::minor-ticks (s/coll-of number?))

(s/fdef app.scale/calculate-scale-unit
  :args (s/cat :max-x ::pos-number)
  :ret  ::pos-number)

(s/fdef app.scale/scale-ticks
  :args (s/cat :opts (s/keys :req-un [::max-depth ::x-scale]
                             :opt-un [::origin]))
  :ret  (s/keys :req-un [::major-ticks ::minor-ticks]))

(s/fdef app.scale/get-ticks
  :args (s/cat :max-x number? :unit number?)
  :ret  (s/coll-of number?))

(s/fdef app.scale/tick-position
  :args (s/cat :origin (s/nilable ::origin)
               :max-depth (s/nilable number?)
               :label number?)
  :ret  number?)

(s/fdef app.scale/label-value
  :args (s/cat :origin (s/nilable ::origin)
               :max-depth (s/nilable number?)
               :tick number?)
  :ret  number?)

(s/fdef app.scale/label-decimals
  :args (s/cat :max-depth (s/nilable number?))
  :ret  nat-int?)

(s/fdef app.scale/format-label
  :args (s/cat :origin (s/nilable ::origin)
               :max-depth (s/nilable number?)
               :tick number?)
  :ret  string?)

;; ----- Layout and utilities -----

(s/fdef app.layout/compute-col-gaps
  :args (s/cat :active-cols (s/coll-of ::metadata-header)
               :col-spacing (s/nilable number?))
  :ret  (s/coll-of number? :kind vector?))

(s/fdef app.util/clamp
  :args (s/cat :value number? :min-v number? :max-v number?)
  :ret  number?)

;; ----- Color -----

(s/def ::color-field-type #{:numeric :date :categorical})
(s/def ::type-override #{:auto :categorical :numeric :date})

(s/fdef app.color/infer-field-type
  :args (s/cat :metadata-rows (s/coll-of ::metadata-row)
               :field-key keyword?)
  :ret  ::color-field-type)

(s/fdef app.color/resolve-field-type
  :args (s/cat :values (s/coll-of (s/nilable string?))
               :type-override ::type-override)
  :ret  ::color-field-type)

(s/fdef app.color/build-color-map
  :args (s/cat :tips (s/coll-of map?)
               :field-key keyword?
               :palette-id (s/nilable keyword?)
               :type-override ::type-override)
  :ret  (s/map-of string? string?))

(s/fdef app.color/palette-options
  :args (s/cat :field-type ::color-field-type)
  :ret  (s/coll-of map?))
