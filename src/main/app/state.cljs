(ns app.state
  "Centralized application state for Phylo.

  All shared state is one map held in a single atom, [[!state]]. It is
  a `defonce`, so it survives shadow-cljs hot reloads.

  - [[fields]] is the only place a state key is declared. Each entry
    gives the key's default and a predicate for accepting an imported
    value. Defaults, export, and import are all derived from it.
  - Components read state with the [[use-app-state]] hook.
  - Changes to one key go through [[set-value!]], [[update-value!]], or
    a [[setter]] callback.
  - Changes that touch several keys are pure `state -> state` functions
    (e.g. [[load-tree]], [[reroot]]) applied with `swap!`, so they
    commit atomically and can be tested without a browser."
  (:require [cljs.spec.alpha :as s]
            [app.newick :as newick]
            [app.specs :as specs]
            [app.tree :as tree]
            [uix.core :as uix]))

;; ===== Field declarations =====

(defn- pos-number? [v] (and (number? v) (pos? v)))

(defn- maps? [v] (and (sequential? v) (every? map? v)))

(defn- position? [v]
  (and (map? v) (number? (:x v)) (number? (:y v))))

(def fields
  "Every key in the app state, as `{key {:default value :valid? pred}}`.

  `:valid?` decides whether a value from an imported payload is
  accepted; a rejected value falls back to `:default`."
  {;; --- Data ---
   ;; Parsed tree map (see `:app.specs/tree-node`), or nil when no tree is loaded.
   :tree                      {:default nil :valid? (some-fn nil? map?)}
   ;; Vector of row maps, header keyword -> string.
   :metadata-rows             {:default [] :valid? maps?}
   ;; Vector of column configs (see `:app.specs/metadata-header`). The first is the ID column.
   :active-cols               {:default [] :valid? maps?}

   ;; --- Layout ---
   :x-mult                    {:default 0.5 :valid? pos-number?}   ; horizontal zoom
   :y-mult                    {:default 30 :valid? pos-number?}    ; pixels between tips
   :col-spacing               {:default 4 :valid? number?}         ; px between metadata columns
   :left-shift-px             {:default 0 :valid? number?}         ; shift of tree + metadata
   :tree-metadata-gap-px      {:default 0 :valid? number?}         ; may be negative

   ;; --- Scale ---
   ;; Display multiplier for branch lengths, e.g. the number of core SNP sites.
   :branch-length-mult        {:default 1 :valid? pos-number?}
   :scale-units-label         {:default "" :valid? string?}
   :scale-origin              {:default :tips :valid? #{:tips :root}}

   ;; --- Display toggles ---
   :show-internal-markers     {:default false :valid? boolean?}
   :show-scale-gridlines      {:default false :valid? boolean?}
   :show-distance-from-origin {:default false :valid? boolean?}
   :show-distance-from-node   {:default false :valid? boolean?}
   :align-leaf-labels         {:default false :valid? boolean?}
   :show-pixel-grid           {:default false :valid? boolean?}    ; debug grid

   ;; --- Metadata panel ---
   :metadata-panel-collapsed        {:default true :valid? boolean?}
   :metadata-panel-height           {:default 250 :valid? number?}
   :metadata-panel-last-drag-height {:default 250 :valid? number?}

   ;; --- Selection and highlights ---
   :selected-ids              {:default #{} :valid? set?}          ; leaf names
   :highlights                {:default {} :valid? map?}           ; leaf name -> CSS color
   :highlight-color           {:default "#4682B4" :valid? string?} ; current brush color
   ;; `:id` of the ctrl-clicked node, used for re-rooting and distances. IDs come
   ;; from `tree/assign-node-ids`, so they are only meaningful for the current `:tree`.
   :active-reference-node-id  {:default nil :valid? (some-fn nil? nat-int?)}

   ;; --- Auto-coloring ---
   :color-by-enabled?         {:default false :valid? boolean?}
   :color-by-field            {:default nil :valid? (some-fn nil? keyword?)}
   :color-by-palette          {:default :bright
                               :valid? #{:bright :contrast :pastel :blue-red :teal-gold}}
   :color-by-type-override    {:default :auto
                               :valid? #{:auto :categorical :numeric :date}}

   ;; --- Legend ---
   :legend-pos                {:default nil :valid? (some-fn nil? position?)} ; SVG user space
   :legend-collapsed?         {:default false :valid? boolean?}
   :legend-labels             {:default {} :valid? map?}           ; color hex -> label
   :legend-visible?           {:default false :valid? boolean?}})

(def default-state
  "The initial app state."
  (update-vals fields :default))

(defonce ^{:doc "The app state atom. See [[fields]] for its keys."} !state
  (atom default-state))

;; ===== Reading and writing =====

(defn use-app-state
  "Hook returning the current app state map. Re-renders on every change."
  []
  (uix/use-atom !state))

(defn update-value!
  "Applies `f` (and `args`) to the value at state key `k`."
  [k f & args]
  (assert (contains? fields k) (str "Unknown state key: " k))
  (swap! !state update k #(apply f % args))
  nil)

(defn set-value!
  "Sets state key `k` to `v`."
  [k v]
  (update-value! k (constantly v)))

(def ^{:arglists '([k])} setter
  "Returns a one-argument function that sets state key `k`.

  The same function is returned each time for a given key, so it is safe
  to pass as a prop or list as a hook dependency."
  (memoize (fn [k] (fn [v] (set-value! k v)))))

;; ===== Transitions =====
;; Pure `state -> state` functions. Apply with `(swap! !state f ...)`.

(defn load-metadata
  "Replaces the metadata table with the output of [[app.csv/parse-metadata]]."
  [state {:keys [headers data]}]
  (assoc state :metadata-rows data :active-cols headers))

(defn load-tree
  "Replaces the tree and clears everything that described the previous one:
  metadata, selection, highlights, and the reference node."
  [state tree]
  (merge state
         {:tree tree}
         (select-keys default-state [:metadata-rows :active-cols :selected-ids
                                     :highlights :active-reference-node-id])))

(defn reroot
  "Re-roots the tree on the branch leading to the reference node.
  Returns `state` unchanged when there is no such branch."
  [{:keys [tree active-reference-node-id] :as state}]
  (if-let [rerooted (when (and tree active-reference-node-id)
                      (tree/reroot-on-branch (tree/assign-node-ids tree)
                                             active-reference-node-id))]
    (assoc state :tree rerooted :active-reference-node-id nil)
    state))

(defn ladderize
  "Ladderizes the tree in `direction` (`:ascending` or `:descending`).

  Clears the reference node, because reordering changes node IDs."
  [{:keys [tree] :as state} direction]
  (if tree
    (assoc state
           :tree (tree/ladderize tree direction)
           :active-reference-node-id nil)
    state))

;; ===== Export / Import =====

(def ^:private export-version
  "Current schema version for standalone HTML export payloads.

  - 1: the tree was a Newick string under `:newick-str`
  - 2: the tree is flat data under `:tree-rows`, see [[app.tree/tree->rows]]"
  2)

(defn export-state
  "Returns a versioned, EDN-serializable snapshot of app state.

  Intended for embedding into standalone HTML exports."
  []
  (let [{:keys [tree] :as state} @!state]
    {:version export-version
     :state (-> state
                (dissoc :tree)
                (assoc :tree-rows (some-> tree tree/tree->rows)))}))

(defn- import-tree
  "Reads the tree from an exported state map of any version, or nil."
  [{:keys [tree-rows newick-str]}]
  (cond
    (s/valid? ::specs/tree-rows tree-rows) (tree/rows->tree tree-rows)
    (string? newick-str)                   (newick/parse-newick newick-str)))

(defn- migrate
  "Converts an exported state map of any version to current state keys."
  [{:keys [show-branch-lengths] :as state-map}]
  (cond-> (assoc state-map :tree (import-tree state-map))
    (contains? state-map :show-branch-lengths)
    (assoc :show-distance-from-origin show-branch-lengths)))

(defn import-state
  "Converts an exported payload to a complete state map, or nil if the
  payload is not a map.

  Accepts either the `{:version :state}` wrapper or a bare state map.
  Missing and invalid values fall back to their defaults, and unknown
  keys are dropped."
  [payload]
  (when (map? payload)
    (let [state-map (migrate (if (map? (:state payload)) (:state payload) payload))]
      (into {}
            (map (fn [[k {:keys [default valid?]}]]
                   (let [v (get state-map k default)]
                     [k (if (valid? v) v default)])))
            fields))))

(defn apply-export-state!
  "Replaces the app state with an exported payload. Ignores non-map payloads."
  [payload]
  (when-let [state (import-state payload)]
    (reset! !state state)))
