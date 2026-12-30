(ns app.state-test
  "Tests for state transitions and import/export in [[app.state]]."
  (:require [cljs.reader :as reader]
            [cljs.test :refer [deftest testing is use-fixtures]]
            [app.newick :as newick]
            [app.state :as state]
            [app.tree :as tree]))

(use-fixtures :each
  {:before #(reset! state/!state state/default-state)
   :after  #(reset! state/!state state/default-state)})

(deftest apply-export-state-coerces-palette
  (testing "Invalid palette values default to :bright"
    ;; Reset atoms to known state
    (state/set-value! :color-by-palette :contrast)

    ;; Apply export with nil palette
    (state/apply-export-state! {:color-by-palette nil})
    (is (= :bright (:color-by-palette @state/!state)))

    ;; Apply export with invalid string
    (state/apply-export-state! {:color-by-palette "invalid"})
    (is (= :bright (:color-by-palette @state/!state)))

    ;; Apply export with invalid keyword
    (state/apply-export-state! {:color-by-palette :unknown})
    (is (= :bright (:color-by-palette @state/!state)))

    ;; Apply export with missing palette key (should use default from export-defaults)
    (state/apply-export-state! {:newick-str nil})
    (is (= :bright (:color-by-palette @state/!state))))

  (testing "Valid categorical palette values are preserved"
    (state/apply-export-state! {:color-by-palette :bright})
    (is (= :bright (:color-by-palette @state/!state)))

    (state/apply-export-state! {:color-by-palette :contrast})
    (is (= :contrast (:color-by-palette @state/!state)))

    (state/apply-export-state! {:color-by-palette :pastel})
    (is (= :pastel (:color-by-palette @state/!state))))

  (testing "Valid gradient palette values are preserved"
    (state/apply-export-state! {:color-by-palette :blue-red})
    (is (= :blue-red (:color-by-palette @state/!state)))

    (state/apply-export-state! {:color-by-palette :teal-gold})
    (is (= :teal-gold (:color-by-palette @state/!state)))))

(deftest apply-export-state-coerces-type-override
  (testing "Invalid type override values default to :auto"
    ;; Reset atoms to known state
    (state/set-value! :color-by-type-override :categorical)

    ;; Apply export with nil type override
    (state/apply-export-state! {:color-by-type-override nil})
    (is (= :auto (:color-by-type-override @state/!state)))

    ;; Apply export with invalid string
    (state/apply-export-state! {:color-by-type-override "invalid"})
    (is (= :auto (:color-by-type-override @state/!state)))

    ;; Apply export with invalid keyword
    (state/apply-export-state! {:color-by-type-override :unknown})
    (is (= :auto (:color-by-type-override @state/!state)))

    ;; Apply export with missing type override key (should use default from export-defaults)
    (state/apply-export-state! {:newick-str nil})
    (is (= :auto (:color-by-type-override @state/!state))))

  (testing "Valid type override values are preserved"
    (state/apply-export-state! {:color-by-type-override :auto})
    (is (= :auto (:color-by-type-override @state/!state)))

    (state/apply-export-state! {:color-by-type-override :categorical})
    (is (= :categorical (:color-by-type-override @state/!state)))

    (state/apply-export-state! {:color-by-type-override :numeric})
    (is (= :numeric (:color-by-type-override @state/!state)))

    (state/apply-export-state! {:color-by-type-override :date})
    (is (= :date (:color-by-type-override @state/!state)))))

(deftest apply-export-state-handles-versioned-payload
  (testing "Accepts versioned payload wrapper and coerces invalid values"
    ;; Reset atoms to known state
    (state/set-value! :color-by-palette :contrast)
    (state/set-value! :color-by-type-override :categorical)

    ;; Apply versioned export with invalid values
    (state/apply-export-state!
     {:version 1
      :state {:color-by-palette :invalid
              :color-by-type-override :invalid}})

    (is (= :bright (:color-by-palette @state/!state)))
    (is (= :auto (:color-by-type-override @state/!state)))))

(deftest apply-export-state-handles-hand-edited-export
  (testing "Safely handles malformed hand-edited exports"
    ;; Reset atoms to known state
    (state/set-value! :color-by-palette :contrast)
    (state/set-value! :color-by-type-override :categorical)

    ;; Simulate a hand-edited export with unexpected values
    (state/apply-export-state!
     {:newick-str "((A:1,B:1):1,C:2);"
      :color-by-palette "bright"  ;; Wrong type (string instead of keyword)
      :color-by-type-override 123})  ;; Wrong type (number)

    ;; Should default to safe values
    (is (= :bright (:color-by-palette @state/!state)))
    (is (= :auto (:color-by-type-override @state/!state)))))

;; ===== Field declarations =====

(deftest defaults-are-valid
  (testing "Every field's default passes its own predicate"
    (doseq [[k {:keys [default valid?]}] state/fields]
      (is (valid? default) (str k)))))

(deftest unknown-state-key-throws
  (testing "Writing an undeclared key fails instead of adding it"
    (is (thrown? js/Error (state/set-value! :x-mlut 1)))
    (is (= state/default-state @state/!state))))

;; ===== Export round-trip =====

(def ^:private example-tree
  (newick/newick->map "((A:1,B:2)C:1,'D 1':3)Root;"))

(deftest export-round-trip
  (testing "State survives export, printing, reading, and import"
    (swap! state/!state
           #(-> %
                (state/load-tree example-tree)
                (state/load-metadata {:headers [{:key :id :label "ID" :width 120}]
                                      :data [{:id "A"} {:id "B"}]})
                (assoc :selected-ids #{"A"}
                       :highlights {"B" "#ff0000"}
                       :active-reference-node-id 2
                       :tree-metadata-gap-px -40
                       :color-by-field :id
                       :legend-pos {:x 5 :y 6})))
    (let [before @state/!state
          payload (reader/read-string (pr-str (state/export-state)))]
      (reset! state/!state state/default-state)
      (state/apply-export-state! payload)
      (is (= before @state/!state)))))

(deftest import-version-1-newick
  (testing "Version 1 exports stored the tree as a Newick string"
    (state/apply-export-state!
     {:version 1 :state {:newick-str "(A:1,B:2)Root;" :y-mult 12}})
    (is (= (newick/newick->map "(A:1,B:2)Root;") (:tree @state/!state)))
    (is (= 12 (:y-mult @state/!state)))
    (is (not (contains? @state/!state :newick-str))))
  (testing "Version 1 exports with no tree loaded"
    (state/apply-export-state! {:version 1 :state {:newick-str nil}})
    (is (nil? (:tree @state/!state)))))

(deftest export-deep-tree
  (testing "A deep, ladder-like tree survives printing and reading"
    (let [depth 700
          tree (reduce (fn [node i]
                         {:name nil :branch-length 1
                          :children [node {:name (str "T" i) :branch-length 1 :children []}]})
                       {:name "T0" :branch-length 1 :children []}
                       (range 1 depth))]
      (state/set-value! :tree tree)
      (let [printed (pr-str (state/export-state))]
        (state/set-value! :tree nil)
        (state/apply-export-state! (reader/read-string printed))
        (is (= depth (tree/count-tips (:tree @state/!state))))
        (is (= (tree/tree->rows tree) (tree/tree->rows (:tree @state/!state))))))))

(deftest import-rejects-bad-values
  (testing "Invalid values fall back to defaults and unknown keys are dropped"
    (is (= state/default-state
           (state/import-state {:tree-rows [[nil "root" nil] [5 "bad parent" 1]]
                                :x-mult "wide"
                                :legend-pos {:x 1}
                                :not-a-key 1}))))
  (testing "Non-map payloads are ignored"
    (state/set-value! :y-mult 55)
    (state/apply-export-state! "garbage")
    (is (= 55 (:y-mult @state/!state)))))

;; ===== Transitions =====

(deftest load-tree-clears-previous-tree-data
  (testing "Loading a tree resets data about the old tree but keeps view settings"
    (let [state (-> state/default-state
                    (assoc :selected-ids #{"X"} :highlights {"X" "#fff"}
                           :active-reference-node-id 3 :y-mult 77
                           :metadata-rows [{:id "X"}] :active-cols [{:key :id}])
                    (state/load-tree example-tree))]
      (is (= (assoc state/default-state :tree example-tree :y-mult 77) state)))))

(deftest reroot-transition
  (let [tips #(into #{} (map :name) (tree/get-leaves %))
        loaded (state/load-tree state/default-state example-tree)]
    (testing "Re-roots on the reference node's branch and clears the reference"
      ;; IDs are depth-first: Root 0, C 1, A 2, B 3, 'D 1' 4
      (let [{:keys [tree active-reference-node-id]}
            (state/reroot (assoc loaded :active-reference-node-id 2))]
        (is (= "A" (:name (first (:children tree)))))
        (is (= (tips example-tree) (tips tree)))
        (is (nil? active-reference-node-id))))
    (testing "No-op without a usable reference node"
      (is (= loaded (state/reroot loaded)))
      (let [at-root (assoc loaded :active-reference-node-id 0)]
        (is (= at-root (state/reroot at-root))))
      (is (= state/default-state (state/reroot state/default-state))))))

(deftest ladderize-transition
  (testing "Reorders the tree and clears the now-stale reference node"
    (let [loaded (-> state/default-state
                     (state/load-tree (newick/newick->map "(A:1,(B:1,C:1)D:1)Root;"))
                     (assoc :active-reference-node-id 1))
          {:keys [tree active-reference-node-id]} (state/ladderize loaded :ascending)]
      (is (= ["D" "A"] (map :name (:children tree))))
      (is (nil? active-reference-node-id))))
  (testing "No-op without a tree"
    (is (= state/default-state (state/ladderize state/default-state :ascending)))))
