(ns app.layout-test
  "Tests for [[app.layout]] helpers."
  (:require [cljs.test :refer [deftest testing is]]
            [app.layout :refer [LAYOUT legend-placement]]))

(def ^:private margin (:legend-margin LAYOUT))

(defn- place [canvas visible legend y]
  (legend-placement {:canvas-height canvas :visible-height visible
                     :legend-height legend :y y}))

(deftest legend-placement-test
  (testing "a legend inside the tree canvas doesn't change the SVG height"
    (is (= {:y 20 :max-y (- 500 100 margin) :svg-height 500}
           (place 500 300 100 20))))

  (testing "the legend can go below a short tree, down to the visible bottom"
    (let [max-y (- 800 100 margin)]
      (is (= {:y max-y :max-y max-y :svg-height 800}
             (place 300 800 100 max-y)))))

  (testing "a low legend stays in place and uncut when the tree gets shorter"
    (is (= {:y 550 :svg-height (+ 550 100 margin)}
           (select-keys (place 300 800 100 550) [:y :svg-height]))))

  (testing "the legend moves up when its position is beyond the available space"
    (is (= {:y (- 400 100 margin) :svg-height 400}
           (select-keys (place 300 400 100 3000) [:y :svg-height]))))

  (testing "a legend taller than the available space grows the SVG"
    (is (= {:y 0 :max-y 0 :svg-height (+ 900 margin)}
           (place 300 400 900 50))))

  (testing "an unset position is treated as the top"
    (is (= 0 (:y (place 500 300 100 nil))))))
