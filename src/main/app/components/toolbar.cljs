(ns app.components.toolbar
  "Toolbar and control panel components.

  Contains [[Toolbar]] (file loaders, sliders, toggles). Reads shared
  state via [[app.state/use-app-state]]."
  (:require [uix.core :as uix :refer [defui $]]
            [app.csv :as csv]
            [clojure.string :as str]
            [app.import.arborview :as arbor]
            [app.import.nextstrain :as nextstrain]
            [app.state :as state]
            [app.export.html :as export-html]
            [app.export.pdf :as export-pdf]
            [app.export.svg :as export-svg]
            [app.layout :refer [LAYOUT]]
            [app.io :as io]
            [app.newick :as newick]
            [app.tree :as tree]))

;; ===== Style constants =====

(def ^:private toolbar-font
  "System sans-serif font stack for the toolbar."
  "-apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif")

(def ^:private navy "#003366")

(def ^:private label-style
  {:font-family toolbar-font
   :font-size "13px"
   :font-weight 600
   :color navy
   :white-space "nowrap"})

(def ^:private section-style
  "Shared style for visually grouped toolbar sections."
  {:display "flex"
   :align-items "center"
   :gap "8px"
   :padding "4px 8px"
   :background "#f0f2f5"
   :border-radius "6px"})

(def ^:private group-style
  {:display "flex"
   :align-items "center"
   :gap "10px"
   :padding "4px 6px"
   :border "1px solid #dee2e6"
   :border-radius "8px"
   :background "#ffffff"})

;; ===== Import handlers =====

(defn- load-arborview!
  "Loads the tree and metadata from an ArborView HTML export.
  Keeps the current tree when the file does not contain one."
  [content]
  (let [{:keys [newick-str metadata-raw]} (arbor/parse-arborview-html content)
        new-tree (newick/parse-newick newick-str)
        metadata (when metadata-raw
                   (csv/parse-metadata metadata-raw (:default-col-width LAYOUT)))]
    (swap! state/!state
           (fn [state]
             (cond-> (state/load-tree state (or new-tree (:tree state)))
               metadata (state/load-metadata metadata))))))

;; ===== Main Toolbar =====

(defui Toolbar
  "Renders the control panel with file loaders, layout sliders, and toggles.

  Reads all state via [[app.state/use-app-state]], so this component
  requires no props."
  [_props]
  (let [{:keys [tree
                x-mult y-mult
                col-spacing tree-metadata-gap-px
                show-internal-markers show-scale-gridlines
                show-distance-from-origin show-distance-from-node
                scale-origin align-leaf-labels
                branch-length-mult scale-units-label
                active-reference-node-id]} (state/use-app-state)
        reference-node-name
        (uix/use-memo
         (fn []
           (when (and tree show-distance-from-node active-reference-node-id)
             (tree/node-name (tree/assign-node-ids tree) active-reference-node-id)))
         [tree show-distance-from-node active-reference-node-id])
        ;; Local draft for the multiplier so the user can freely edit the
        ;; text field (including clearing it) before pressing Apply.
        [draft-mult set-draft-mult!] (uix/use-state (str branch-length-mult))
        draft-mult-valid? (let [v (js/parseFloat draft-mult)]
                            (and (not (js/isNaN v)) (pos? v)))
        ;; Keep draft in sync when the committed value changes externally
        ;; (e.g. after state import or ×1 reset).
        _ (uix/use-effect
           (fn [] (set-draft-mult! (str branch-length-mult)))
           [branch-length-mult])]
    ($ :div {:style {:background "#ffffff"
                     :border-bottom "2px solid #e2e6ea"
                     :display "flex"
                     :flex-direction "row"
                     :font-family toolbar-font
                     :color navy}}

       ;; ── Title panel ──
       ($ :header {:style {:display "flex"
                           :align-items "center"
                           :justify-content "center"
                           :padding "0 16px"
                           :border-right "2px solid #e2e6ea"
                           :flex-shrink "0"
                           :background "#ffffff"}}
          ($ :h1 {:style {:font-size "18px"
                          :font-weight 600
                          :margin 0
                          :letter-spacing "0.5px"
                          :writing-mode "vertical-rl"
                          :text-orientation "mixed"
                          :transform "rotate(180deg)"
                          :color navy
                          :font-family toolbar-font}}
             "Phylo Viewer"))

       ;; ── Control rows ──
       ($ :div {:style {:display "flex"
                        :flex-direction "column"
                        :flex "1"
                        :min-width "0"}}

          ;; ── Row 1: Imports | Exports ──
          ($ :div {:style {:display "flex"
                           :align-items "center"
                           :gap "12px"
                           :padding "4px 8px"
                           :border-bottom "1px solid #e2e6ea"}}

             ($ :span {:style {:font-size "10px" :font-weight 700 :letter-spacing "0.08em"
                               :text-transform "uppercase" :color "#8893a2"
                               :white-space "nowrap" :align-self "center"
                               :width "52px" :flex-shrink "0"}}
                "I/O")

             ;; ── Import ──
             ($ :div {:style group-style}
                ($ :div {:style (merge section-style {:gap "12px"})}
                   ($ :div {:style {:display "flex" :align-items "center" :gap "6px"}}
                      ($ :label {:style label-style} "Tree")
                      ($ :input {:type "file"
                                 :accept ".nwk,.newick,.tree,.txt"
                                 :style {:font-family toolbar-font :font-size "12px" :color navy}
                                 :on-change #(io/read-file! % (fn [content]
                                                                (swap! state/!state state/load-tree (newick/parse-newick content))))}))
                   ($ :div {:style {:display "flex" :align-items "center" :gap "6px"}}
                      ($ :label {:style label-style} "Metadata")
                      ($ :input {:type "file"
                                 :accept ".csv,.tsv,.txt"
                                 :style {:font-family toolbar-font :font-size "12px" :color navy}
                                 :on-change #(io/read-file! % (fn [content]
                                                                (swap! state/!state state/load-metadata
                                                                       (csv/parse-metadata content (:default-col-width LAYOUT)))))})))
                ($ :div {:style section-style}
                   ($ :div {:style {:display "flex" :align-items "center" :gap "6px"}}
                      ($ :label {:style label-style} "ArborView HTML")
                      ($ :input {:type "file"
                                 :accept ".html,.htm"
                                 :style {:font-family toolbar-font :font-size "12px" :color navy}
                                 :on-change #(io/read-file! % (fn [content]
                                                                (load-arborview! content)))}))
                   ($ :div {:style {:display "flex" :align-items "center" :gap "6px"}}
                      ($ :label {:style label-style} "Nextstrain JSON")
                      ($ :input {:type "file"
                                 :accept ".json"
                                 :style {:font-family toolbar-font :font-size "12px" :color navy}
                                 :on-change #(io/read-file! % (fn [content]
                                                                (when-let [tree (:tree (nextstrain/parse-nextstrain-json content))]
                                                                  (swap! state/!state state/load-tree tree))))}))))

             ;; ── Export ──
             ($ :div {:style (merge group-style {:margin-left "auto"})}
                ($ :button {:on-click (fn [_] (export-svg/export-svg!))
                            :style {:font-family toolbar-font
                                    :font-size "13px"
                                    :font-weight 600
                                    :color navy
                                    :padding "6px 12px"
                                    :cursor "pointer"
                                    :background "#f0f2f5"
                                    :border (str "1px solid " navy)
                                    :border-radius "6px"
                                    :transition "background 0.15s"}}
                   "⇩ SVG")
                ($ :button {:on-click (fn [_] (export-html/export-html!))
                            :style {:font-family toolbar-font
                                    :font-size "13px"
                                    :font-weight 600
                                    :color navy
                                    :padding "6px 12px"
                                    :cursor "pointer"
                                    :background "#f0f2f5"
                                    :border (str "1px solid " navy)
                                    :border-radius "6px"
                                    :transition "background 0.15s"}}
                   "⇩ HTML")
                ($ :button {:on-click (fn [_] (export-pdf/export-pdf!))
                            :style {:font-family toolbar-font
                                    :font-size "13px"
                                    :font-weight 600
                                    :color navy
                                    :padding "6px 12px"
                                    :cursor "pointer"
                                    :background "#f0f2f5"
                                    :border (str "1px solid " navy)
                                    :border-radius "6px"
                                    :transition "background 0.15s"}}
                   "⇩ PDF")))

          ;; ── Row 2: Toggles | Scale ──
          ($ :div {:style {:display "flex"
                           :gap "12px"
                           :align-items "center"
                           :flex-wrap "wrap"
                           :padding "4px 8px"
                           :border-bottom "1px solid #e2e6ea"}}

             ($ :span {:style {:font-size "10px" :font-weight 700 :letter-spacing "0.08em"
                               :text-transform "uppercase" :color "#8893a2"
                               :white-space "nowrap" :align-self "center"
                               :width "52px" :flex-shrink "0"}}
                "Display")

             ;; ── Toggles ──
             ($ :div {:style group-style}
                ($ :div {:style (merge section-style {:gap "10px" :flex-wrap "wrap"})}
                   ($ :label {:style (merge label-style {:display "flex" :align-items "center" :gap "4px" :cursor "pointer"})}
                      ($ :input {:type "checkbox"
                                 :checked align-leaf-labels
                                 :style {:accent-color navy}
                                 :on-change #(state/set-value! :align-leaf-labels (not align-leaf-labels))})
                      "Align Labels")
                   ($ :label {:style (merge label-style {:display "flex" :align-items "center" :gap "4px" :cursor "pointer"})}
                      ($ :input {:type "checkbox"
                                 :checked show-internal-markers
                                 :style {:accent-color navy}
                                 :on-change #(state/set-value! :show-internal-markers (not show-internal-markers))})
                      "Internal Nodes")
                   ($ :label {:style (merge label-style {:display "flex" :align-items "center" :gap "4px" :cursor "pointer"})}
                      ($ :input {:type "checkbox"
                                 :checked show-scale-gridlines
                                 :style {:accent-color navy}
                                 :on-change #(state/set-value! :show-scale-gridlines (not show-scale-gridlines))})
                      "Scale Lines")
                   ($ :label {:style (merge label-style {:display "flex" :align-items "center" :gap "4px" :cursor "pointer"})}
                      ($ :input {:type "checkbox"
                                 :checked show-distance-from-origin
                                 :style {:accent-color navy}
                                 :on-change #(state/set-value! :show-distance-from-origin (not show-distance-from-origin))})
                      "Dist. from Origin")
                   ($ :label {:style (merge label-style {:display "flex" :align-items "center" :gap "4px" :cursor "pointer"})}
                      ($ :input {:type "checkbox"
                                 :checked show-distance-from-node
                                 :style {:accent-color navy}
                                 :on-change #(state/set-value! :show-distance-from-node (not show-distance-from-node))})
                      "Dist. from Node")
                   (when show-distance-from-node
                     ($ :div {:style {:font-size "11px" :color "#8893a2" :font-style "italic" :padding-left "2px" :white-space "nowrap"}}
                        (if active-reference-node-id
                          (str "From: " (if (str/blank? reference-node-name) "(internal node)" reference-node-name))
                          "Ctrl-click a node to set reference")))
                   ($ :div {:style {:display "flex" :align-items "center" :gap "6px"}}
                      ($ :label {:style label-style} "Scale Origin")
                      ($ :select {:value (name scale-origin)
                                  :style {:font-family toolbar-font
                                          :font-size "12px"
                                          :color navy
                                          :border "1px solid #cfd6de"
                                          :border-radius "6px"
                                          :padding "2px 6px"
                                          :background "#ffffff"}
                                  :on-change #(state/set-value! :scale-origin (keyword (.. % -target -value)))}
                         ($ :option {:value "tips"} "Tips")
                         ($ :option {:value "root"} "Root")))))

             ;; ── Scale ──
             ($ :div {:style group-style}
                ($ :div {:style section-style}
                   ($ :label {:style label-style} "Scale Multiplier")
                   ($ :input {:type "number"
                              :min 0.0001
                              :step 1
                              :value draft-mult
                              :style {:width "90px"
                                      :font-family toolbar-font
                                      :font-size "12px"
                                      :color (if draft-mult-valid? navy "#cc0000")
                                      :border (str "1px solid " (if draft-mult-valid? "#cfd6de" "#cc0000"))
                                      :border-radius "6px"
                                      :padding "2px 6px"}
                              :on-change #(set-draft-mult! (.. % -target -value))})
                   ($ :button {:disabled (not draft-mult-valid?)
                               :on-click #(state/set-value! :branch-length-mult (js/parseFloat draft-mult))
                               :title "Apply multiplier"
                               :style {:font-family toolbar-font
                                       :font-size "12px"
                                       :font-weight 600
                                       :color (if draft-mult-valid? navy "#999")
                                       :padding "2px 8px"
                                       :cursor (if draft-mult-valid? "pointer" "default")
                                       :background "#f0f2f5"
                                       :border (str "1px solid " (if draft-mult-valid? navy "#ccc"))
                                       :border-radius "6px"}}
                      "Apply")
                   ($ :button {:on-click (fn [_]
                                           (set-draft-mult! "1")
                                           (state/set-value! :branch-length-mult 1))
                               :title "Reset multiplier to 1"
                               :style {:font-family toolbar-font
                                       :font-size "12px"
                                       :font-weight 600
                                       :color navy
                                       :padding "2px 8px"
                                       :cursor "pointer"
                                       :background "#f0f2f5"
                                       :border (str "1px solid " navy)
                                       :border-radius "6px"}}
                      "×1"))
                ($ :div {:style section-style}
                   ($ :label {:style label-style} "Scale Units")
                   ($ :input {:type "text"
                              :value scale-units-label
                              :placeholder "e.g. SNPs"
                              :style {:width "80px"
                                      :font-family toolbar-font
                                      :font-size "12px"
                                      :color navy
                                      :border "1px solid #cfd6de"
                                      :border-radius "6px"
                                      :padding "2px 6px"}
                              :on-change #(state/set-value! :scale-units-label (.. % -target -value))}))))

          ;; ── Row 3: Sliders | Tree Actions ──
          ($ :div {:style {:display "flex"
                           :gap "12px"
                           :align-items "center"
                           :flex-wrap "wrap"
                           :padding "4px 8px"}}

             ($ :span {:style {:font-size "10px" :font-weight 700 :letter-spacing "0.08em"
                               :text-transform "uppercase" :color "#8893a2"
                               :white-space "nowrap" :align-self "center"
                               :width "52px" :flex-shrink "0"}}
                "Layout")

             ;; ── Sliders ──
             ($ :div {:style group-style}
                ($ :div {:style section-style}
                   ($ :label {:style label-style} "Width")
                   ($ :input {:type "range"
                              :min 0.05 :max 1.5 :step 0.01
                              :value x-mult
                              :style {:width "80px" :accent-color navy}
                              :on-change #(state/set-value! :x-mult (js/parseFloat (.. % -target -value)))}))
                ($ :div {:style section-style}
                   ($ :label {:style label-style} "Height")
                   ($ :input {:type "range"
                              :min 10 :max 100
                              :value y-mult
                              :style {:width "80px" :accent-color navy}
                              :on-change #(state/set-value! :y-mult (js/parseInt (.. % -target -value) 10))}))
                ($ :div {:style section-style}
                   ($ :label {:style label-style} "Tree-Metadata Gap")
                   ($ :input {:type "range"
                              :min -50 :max 200 :step 1
                              :value tree-metadata-gap-px
                              :style {:width "80px" :accent-color navy}
                              :on-change #(state/set-value! :tree-metadata-gap-px (js/parseInt (.. % -target -value) 10))}))
                ($ :div {:style section-style}
                   ($ :label {:style label-style} "Metadata Columns")
                   ($ :input {:type "range"
                              :min 0 :max 50 :step 1
                              :value col-spacing
                              :style {:width "64px" :accent-color navy}
                              :on-change #(state/set-value! :col-spacing (js/parseInt (.. % -target -value) 10))})))

             ;; ── Tree Actions ──
             ($ :div {:style group-style}
                ($ :div {:style section-style}
                   ($ :button {:disabled (nil? active-reference-node-id)
                               :on-click (fn [_] (swap! state/!state state/reroot))
                               :style {:font-family toolbar-font :font-size "12px" :font-weight 600
                                       :color (if (nil? active-reference-node-id) "#999" navy)
                                       :padding "2px 8px"
                                       :cursor (if (nil? active-reference-node-id) "default" "pointer")
                                       :background "#f0f2f5"
                                       :border (str "1px solid " (if (nil? active-reference-node-id) "#ccc" navy))
                                       :border-radius "6px"}}
                      "Re-root Tree")
                   ($ :button {:disabled (nil? tree)
                               :on-click (fn [_] (swap! state/!state state/ladderize :ascending))
                               :style {:font-family toolbar-font :font-size "12px" :font-weight 600
                                       :color navy :padding "2px 8px" :cursor "pointer"
                                       :background "#f0f2f5"
                                       :border (str "1px solid " navy)
                                       :border-radius "6px"}}
                      "Ladderize ↓")
                   ($ :button {:disabled (nil? tree)
                               :on-click (fn [_] (swap! state/!state state/ladderize :descending))
                               :style {:font-family toolbar-font :font-size "12px" :font-weight 600
                                       :color navy :padding "2px 8px" :cursor "pointer"
                                       :background "#f0f2f5"
                                       :border (str "1px solid " navy)
                                       :border-radius "6px"}}
                      "Ladderize ↑"))))))))
