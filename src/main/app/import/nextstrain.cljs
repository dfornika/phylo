(ns app.import.nextstrain
  "Parser for Nextstrain JSON exports.

  Extracts the 'tree' object and converts it into the app's tree map
  (see `:app.specs/tree-node`)."
  (:require [clojure.string :as str]))

(defn- parse-div
  "Returns a numeric divergence value when present, else nil."
  [node]
  (let [div (get-in node [:node_attrs :div])]
    (cond
      (number? div) div
      (map? div) (let [v (:value div)]
                   (when (number? v) v))
      :else nil)))

(defn- node-name
  "Returns the node name as a string, or nil when missing."
  [node]
  (let [name (:name node)]
    (when (string? name) name)))

(defn- normalize-div
  "Normalizes divergence by falling back to parent-div when missing."
  [node parent-div]
  (let [div (parse-div node)]
    (cond
      (number? div) div
      (number? parent-div) parent-div
      :else 0)))

(defn- to-tree-map
  "Converts a Nextstrain node into the internal tree-node map."
  [node parent-div is-root?]
  (let [div (normalize-div node parent-div)
        branch-length (if is-root?
                        nil
                        (if (number? parent-div)
                          (- div parent-div)
                          0))
        children (mapv #(to-tree-map % div false) (:children node))]
    {:name (node-name node)
     :branch-length branch-length
     :children children}))

(defn parse-nextstrain-json
  "Parses Nextstrain JSON and returns a map with the tree when successful.

  Returns `{:tree tree-map}`, `{:error :invalid-json}` when the input is
  not valid JSON, or nil when there is no tree in it.

  Expected shape: top-level object with a 'tree' field. Each node should
  have optional :name, :node_attrs {:div ...}, and :children."
  [json-str]
  (when (and json-str (not (str/blank? json-str)))
    (try
      (let [parsed (js->clj (js/JSON.parse json-str) :keywordize-keys true)
            tree (:tree parsed)]
        (when (map? tree)
          {:tree (to-tree-map tree nil true)}))
      (catch :default _err
        {:error :invalid-json}))))
