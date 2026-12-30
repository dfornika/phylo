(ns app.nextstrain-import-test
  "Tests for Nextstrain JSON import parsing."
  (:require [cljs.test :refer [deftest testing is]]
            [app.import.nextstrain :as nextstrain]))

(deftest parse-nextstrain-json-basic
  (testing "Converts a simple Nextstrain tree into a tree map"
    (let [json "{\"tree\":{\"name\":\"root\",\"node_attrs\":{\"div\":0},\"children\":[{\"name\":\"A\",\"node_attrs\":{\"div\":0.1}},{\"name\":\"B\",\"node_attrs\":{\"div\":{\"value\":0.2}}}]}}"
          {:keys [tree]} (nextstrain/parse-nextstrain-json json)]
      (is (= {:name "root" :branch-length nil
              :children [{:name "A" :branch-length 0.1 :children []}
                         {:name "B" :branch-length 0.2 :children []}]}
             tree)))))

(deftest parse-nextstrain-json-missing-div
  (testing "Defaults missing div to zero branch length"
    (let [json "{\"tree\":{\"name\":\"root\",\"node_attrs\":{\"div\":0},\"children\":[{\"name\":\"A\"}]}}"
          {:keys [tree]} (nextstrain/parse-nextstrain-json json)]
      (is (= {:name "root" :branch-length nil
              :children [{:name "A" :branch-length 0 :children []}]}
             tree)))))

(deftest parse-nextstrain-json-name-with-space
  (testing "Keeps names with spaces as they are"
    (let [json "{\"tree\":{\"name\":\"root\",\"node_attrs\":{\"div\":0},\"children\":[{\"name\":\"A B\",\"node_attrs\":{\"div\":0.1}}]}}"
          {:keys [tree]} (nextstrain/parse-nextstrain-json json)]
      (is (= ["A B"] (map :name (:children tree)))))))

(deftest parse-nextstrain-json-nested-tree
  (testing "Handles nested trees with multiple levels"
    (let [json "{\"tree\":{\"name\":\"root\",\"node_attrs\":{\"div\":0},\"children\":[{\"name\":\"A\",\"node_attrs\":{\"div\":0.1},\"children\":[{\"name\":\"A1\",\"node_attrs\":{\"div\":0.2}},{\"name\":\"A2\",\"node_attrs\":{\"div\":0.3}}]},{\"name\":\"B\",\"node_attrs\":{\"div\":0.15}}]}}"
          {:keys [tree]} (nextstrain/parse-nextstrain-json json)]
      (is (= ["A" "B"] (map :name (:children tree))))
      (is (= ["A1" "A2"] (map :name (:children (first (:children tree))))))
      ;; Lengths are differences of divergences, so allow for rounding.
      (is (every? true? (map #(< (abs (- %1 %2)) 1e-9)
                             [0.1 0.1 0.2 0.15]
                             (keep :branch-length (tree-seq (comp seq :children) :children tree))))))))

(deftest parse-nextstrain-json-div-map-missing-value
  (testing "Handles div as map with missing value field"
    (let [json "{\"tree\":{\"name\":\"root\",\"node_attrs\":{\"div\":0},\"children\":[{\"name\":\"A\",\"node_attrs\":{\"div\":{\"other\":0.1}}}]}}"
          {:keys [tree]} (nextstrain/parse-nextstrain-json json)]
      (is (= {:name "root" :branch-length nil
              :children [{:name "A" :branch-length 0 :children []}]}
             tree)))))

(deftest parse-nextstrain-json-div-map-non-numeric-value
  (testing "Handles div as map with non-numeric value field"
    (let [json "{\"tree\":{\"name\":\"root\",\"node_attrs\":{\"div\":0},\"children\":[{\"name\":\"A\",\"node_attrs\":{\"div\":{\"value\":\"not-a-number\"}}}]}}"
          {:keys [tree]} (nextstrain/parse-nextstrain-json json)]
      (is (= {:name "root" :branch-length nil
              :children [{:name "A" :branch-length 0 :children []}]}
             tree)))))

(deftest parse-nextstrain-json-invalid-json
  (testing "Returns error map for invalid JSON"
    (let [json "{invalid json"
          result (nextstrain/parse-nextstrain-json json)]
      (is (= {:error :invalid-json} result)))))

(deftest parse-nextstrain-json-null-input
  (testing "Returns nil for null input"
    (let [result (nextstrain/parse-nextstrain-json nil)]
      (is (nil? result)))))

(deftest parse-nextstrain-json-blank-input
  (testing "Returns nil for blank input"
    (let [result (nextstrain/parse-nextstrain-json "")]
      (is (nil? result)))))

(deftest parse-nextstrain-json-no-tree-field
  (testing "Returns nil when top-level object lacks 'tree' field"
    (let [json "{\"other\":{\"name\":\"root\"}}"
          result (nextstrain/parse-nextstrain-json json)]
      (is (nil? result)))))

(deftest parse-nextstrain-json-node-without-name
  (testing "Handles nodes with no name"
    (let [json "{\"tree\":{\"node_attrs\":{\"div\":0},\"children\":[{\"name\":\"A\",\"node_attrs\":{\"div\":0.1}},{\"node_attrs\":{\"div\":0.2}}]}}"
          {:keys [tree]} (nextstrain/parse-nextstrain-json json)]
      (is (= {:name nil :branch-length nil
              :children [{:name "A" :branch-length 0.1 :children []}
                         {:name nil :branch-length 0.2 :children []}]}
             tree)))))

(deftest parse-nextstrain-json-internal-node-without-name
  (testing "Handles internal nodes with no name"
    (let [json "{\"tree\":{\"name\":\"root\",\"node_attrs\":{\"div\":0},\"children\":[{\"node_attrs\":{\"div\":0.1},\"children\":[{\"name\":\"A1\",\"node_attrs\":{\"div\":0.2}}]},{\"name\":\"B\",\"node_attrs\":{\"div\":0.15}}]}}"
          {:keys [tree]} (nextstrain/parse-nextstrain-json json)]
      (is (= {:name "root" :branch-length nil
              :children [{:name nil :branch-length 0.1
                          :children [{:name "A1" :branch-length 0.1 :children []}]}
                         {:name "B" :branch-length 0.15 :children []}]}
             tree)))))
