(ns app.specs-test
  "Tests for the specs in [[app.specs]] and their generators."
  (:require [cljs.test :refer [deftest testing is]]
            [cljs.spec.alpha :as s]
            [app.specs :as specs]
            ;; Load custom generators so s/exercise works
            [app.spec-generators]))

;; ===== Recursive specs =====

(deftest positioned-node-checks-children
  (testing "Children of a positioned node must be positioned too"
    (let [leaf {:name "A" :branch-length 1 :children []}
          root {:name nil :branch-length nil :x 0 :y 0 :id 0}]
      (is (s/valid? ::specs/positioned-node
                    (assoc root :children [(assoc leaf :x 1 :y 0 :id 1)])))
      (is (not (s/valid? ::specs/positioned-node
                         (assoc root :children [leaf])))))))

;; ===== s/exercise — generator smoke tests =====
;; Verify that the custom generators attached to specs produce
;; values that conform to those specs.

(deftest exercise-tree-node
  (testing "s/exercise ::tree-node generates valid trees"
    (let [samples (s/exercise ::specs/tree-node 10)]
      (is (= 10 (count samples)))
      (doseq [[value conformed] samples]
        (is (s/valid? ::specs/tree-node value)
            (str "Generated tree-node failed validation: " (pr-str value)))))))

(deftest exercise-positioned-node
  (testing "s/exercise ::positioned-node generates valid positioned nodes"
    (let [samples (s/exercise ::specs/positioned-node 10)]
      (is (= 10 (count samples)))
      (doseq [[value _] samples]
        (is (s/valid? ::specs/positioned-node value))
        (is (contains? value :x))
        (is (contains? value :y))
        (is (contains? value :id))))))

(deftest exercise-metadata-header
  (testing "s/exercise ::metadata-header generates valid headers"
    (let [samples (s/exercise ::specs/metadata-header 10)]
      (is (= 10 (count samples)))
      (doseq [[value _] samples]
        (is (s/valid? ::specs/metadata-header value))
        (is (keyword? (:key value)))
        (is (string? (:label value)))
        (is (pos? (:width value)))))))

(deftest exercise-metadata-row
  (testing "s/exercise ::metadata-row generates valid rows"
    (let [samples (s/exercise ::specs/metadata-row 10)]
      (is (= 10 (count samples)))
      (doseq [[value _] samples]
        (is (s/valid? ::specs/metadata-row value))
        (is (every? keyword? (keys value)))
        (is (every? string? (vals value)))))))

(deftest exercise-column-type
  (testing "s/exercise ::column-type generates valid types"
    (let [samples (s/exercise ::specs/column-type 10)]
      (is (= 10 (count samples)))
      (doseq [[value _] samples]
        (is (#{:date :numeric :string} value))))))
