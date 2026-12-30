(ns app.spec-generators
  "Registers custom generators for recursive and domain-specific specs.

  This namespace lives under `src/dev/` so that `test.check` is only
  required on the dev/test classpath — never in production builds.

  Loading this namespace (via `app.dev-preload` or a test require)
  attaches a generator to each spec already registered in `app.specs`.
  The spec shapes are not restated here, so they can't drift from the
  definitions the app uses. This enables `s/gen`, `s/exercise`, and `stest/check` for:
  - `::specs/pos-number`
  - `::specs/tree-node`
  - `::specs/positioned-node`
  - `::specs/metadata-header`
  - `::specs/metadata-row`"
  (:require [cljs.spec.alpha :as s]
            [clojure.test.check.generators :as gen]
            [app.specs :as specs]
            [app.tree :as tree]))

;; ===== Primitive Specs =====

(s/def ::specs/pos-number
  (s/with-gen
    (s/get-spec ::specs/pos-number)
    #(gen/double* {:min 0.001 :max 1000.0 :NaN? false :infinite? false})))

;; ===== Tree Data Structures =====

(defn gen-tree-node
  "Recursive generator for tree-node maps. `depth` limits nesting."
  [depth]
  (if (<= depth 0)
    ;; Leaf
    (gen/let [nm  (gen/fmap #(apply str %) (gen/vector gen/char-alphanumeric 1 6))
              len (gen/double* {:min 0.0001 :max 10.0 :NaN? false :infinite? false})]
      {:name nm :branch-length len :children []})
    ;; Internal or leaf (biased toward leaves to keep trees small)
    (gen/frequency
     [[1 (gen/let [n   (gen/choose 2 3)
                   cs  (gen/vector (gen-tree-node (dec depth)) n n)
                   nm  (gen/one-of [(gen/return nil)
                                    (gen/fmap #(apply str %)
                                             (gen/vector gen/char-alphanumeric 1 6))])
                   len (gen/one-of [(gen/return nil)
                                    (gen/double* {:min 0.0001 :max 10.0
                                                  :NaN? false :infinite? false})])]
          {:name nm :branch-length len :children cs})]
      [2 (gen/let [nm  (gen/fmap #(apply str %) (gen/vector gen/char-alphanumeric 1 6))
                   len (gen/double* {:min 0.0001 :max 10.0 :NaN? false :infinite? false})]
           {:name nm :branch-length len :children []})]])))

(s/def ::specs/tree-node
  (s/with-gen
    (s/get-spec ::specs/tree-node)
    #(gen-tree-node 3)))

;; Positioned node: the root of a generated tree after real layout.
(s/def ::specs/positioned-node
  (s/with-gen
    (s/get-spec ::specs/positioned-node)
    #(gen/fmap (comp :tree tree/position-tree) (gen-tree-node 2))))

;; ===== Metadata Structures =====

(s/def ::specs/metadata-header
  (s/with-gen
    (s/get-spec ::specs/metadata-header)
    #(gen/let [k    (gen/fmap keyword (gen/fmap (fn [cs] (apply str cs))
                                               (gen/vector gen/char-alpha 2 8)))
               lbl  (gen/fmap (fn [cs] (apply str cs))
                              (gen/vector gen/char-alphanumeric 2 12))
               w    (gen/double* {:min 40.0 :max 300.0 :NaN? false :infinite? false})
               ct   (gen/elements [:date :numeric :string])
               sp   (gen/double* {:min 0.0 :max 20.0 :NaN? false :infinite? false})]
       {:key k :label lbl :width w :column-type ct :spacing sp})))

(s/def ::specs/metadata-row
  (s/with-gen
    (s/get-spec ::specs/metadata-row)
    #(gen/let [id   (gen/fmap (fn [cs] (apply str cs))
                              (gen/vector gen/char-alphanumeric 1 8))
               val1 (gen/fmap str gen/nat)
               val2 (gen/fmap (fn [cs] (apply str cs))
                              (gen/vector gen/char-alphanumeric 1 8))]
       {:id id :col-a val1 :col-b val2})))
