(ns app.components.viewer
  "Top-level viewer components that compose the tree visualization.

  Contains [[PixelGrid]], [[ScaleBar]], [[ScaleGridlines]], [[TreeViewer]],
  [[TreeContainer]], and [[EmptyState]]. TreeContainer derives the
  positioned tree and distances from app state; TreeViewer lays them
  out and passes plain props to the rendering components below it."
  (:require [uix.core :as uix :refer [defui $]]
            [app.state :as state]
            [app.layout :refer [LAYOUT compute-col-gaps legend-placement]]
            [app.tree :as tree]
            [app.color :as color]
            [app.components.tree :refer [PhylogeneticTree]]
            [app.components.metadata :refer [StickyHeader MetadataTable]]
            [app.scale :as scale]
            [app.components.toolbar :refer [Toolbar]]
            [app.components.grid :refer [MetadataGrid]]
            [app.components.resizable-panel :refer [ResizablePanel]]
            [app.components.selection-bar :refer [SelectionBar]]
            [app.components.legend :refer [FloatingLegend legend-height legend-width]]
            [clojure.string :as str]
            [app.util :as util]))

(defui PixelGrid
  "SVG debug grid showing pixel coordinates.

  Renders light dashed lines at regular intervals with axis labels,
  useful for development and layout troubleshooting. Rendered in
  raw SVG pixel space (not affected by tree transforms).

  Props:
  - `:width`   - SVG canvas width in pixels
  - `:height`  - SVG canvas height in pixels
  - `:spacing` - grid line spacing in pixels (default 50)"
  [{:keys [width height spacing]
    :or {spacing 50}}]
  (let [grid-color "rgb(115, 179, 243)"
        label-color "#8ab"
        v-lines (range 0 (inc width) spacing)
        h-lines (range 0 (inc height) spacing)]
    ($ :g {:class "pixel-grid"}
       ;; Vertical lines
       (for [x v-lines]
         ($ :line {:key (str "pgv-" x)
                   :x1 x :y1 0 :x2 x :y2 height
                   :stroke grid-color
                   :stroke-dasharray "2 4"
                   :stroke-width 0.5}))
       ;; Horizontal lines
       (for [y h-lines]
         ($ :line {:key (str "pgh-" y)
                   :x1 0 :y1 y :x2 width :y2 y
                   :stroke grid-color
                   :stroke-dasharray "2 4"
                   :stroke-width 0.5}))
       ;; X-axis labels (top edge)
       (for [x v-lines :when (pos? x)]
         ($ :text {:key (str "pgxl-" x)
                   :x x :y 8
                   :text-anchor "middle"
                   :style {:font-family "monospace" :font-size "8px" :fill label-color}}
            (str x)))
       ;; Y-axis labels (left edge)
       (for [y h-lines :when (pos? y)]
         ($ :text {:key (str "pgyl-" y)
                   :x 2 :y (- y 2)
                   :style {:font-family "monospace" :font-size "8px" :fill label-color}}
            (str y))))))

(defui ScaleBar
  "Renders a solid scale bar with tick marks and labels.

  When `scale-units-label` is non-empty, a units label is rendered as a static
  `<text>` element just past the right end of the scale bar."
  [{:keys [max-depth x-scale scale-origin scale-units-label]}]
  (let [{:keys [major-ticks minor-ticks]} (scale/scale-ticks {:max-depth max-depth
                                                              :x-scale x-scale
                                                              :origin scale-origin})
        ;; All y-coords derived from the single centralised LAYOUT constant.
        bar-y   (:scale-bar-line-y LAYOUT)   ;; -36
        minor-y (- bar-y 2)                  ;; -38
        major-y (- bar-y 4)                  ;; -40
        label-y (- bar-y 8)]                 ;; -44
    ($ :g
       ($ :line {:x1 0 :y1 bar-y
                 :x2 (* max-depth x-scale) :y2 bar-y
                 :stroke "#111" :stroke-width 1})
       (for [t minor-ticks]
         ($ :line {:key (str "scale-minor-" t)
                   :x1 (* t x-scale) :y1 minor-y
                   :x2 (* t x-scale) :y2 bar-y
                   :stroke "#111" :stroke-width 1}))
       (for [t major-ticks]
         ($ :g {:key (str "scale-tick-" t)}
            ($ :line {:x1 (* t x-scale) :y1 major-y
                      :x2 (* t x-scale) :y2 bar-y
                      :stroke "#111" :stroke-width 1})
            ($ :text {:x (* t x-scale) :y label-y
                      :text-anchor "middle"
                      :style {:font-family "monospace"
                              :font-size "10px"
                              :fill "#111"}}
               (scale/format-label scale-origin max-depth t))))
       ;; Optional units label at the right end of the scale bar
       (when (not (str/blank? scale-units-label))
         ($ :text {:x (+ (* max-depth x-scale) 10)
                   :y label-y
                   :text-anchor "start"
                   :style {:font-family "monospace"
                           :font-size "10px"
                           :fill "#666"}}
            scale-units-label)))))

(defui ScaleGridlines
  "Renders evolutionary-distance gridlines as dashed vertical SVG lines.

  Computes human-friendly tick intervals via [[scale/calculate-scale-unit]] and
  [[scale/get-ticks]], then draws one dashed line per tick across the full
  `tree-height`. Intended to be placed as a sibling of the tree and
  metadata in the SVG, inside the translated coordinate group.

  Props:
  - `:max-depth`    - maximum x-coordinate in the tree
  - `:x-scale`      - horizontal scaling factor (pixels per branch-length unit)
  - `:tree-height`  - total height in pixels to span
  - `:scale-origin` - `:tips` or `:root` for tick placement"
  [{:keys [max-depth x-scale tree-height scale-origin]}]
  (let [{:keys [major-ticks]} (scale/scale-ticks {:max-depth max-depth
                                                  :x-scale x-scale
                                                  :origin scale-origin})
        ticks (or (seq major-ticks) [0])]
    ($ :g
       (for [t ticks]
         ($ :line {:key (str "grid-" t)
                   :x1 (* t x-scale) :y1 0
                   :x2 (* t x-scale) :y2 tree-height
                   :stroke "#eee"
                   :stroke-dasharray "4 4"
                   :stroke-width 1})))))

(defn- asset-src
  "Returns a data URL for bundled assets when present, falling back to the path."
  [path]
  (let [assets (.-__PHYLO_ASSET_MAP__ js/window)]
    (or (and assets (aget assets path)) path)))

;; ---- Helpers for SVG coordinate conversion ----
(def ^:private drag-threshold
  "Minimum manhattan-distance (px) before a mousedown→move is treated as
  a box-select rather than an accidental click."
  5)

(defui TreeViewer
  "Top-level visualization shell that combines toolbar, metadata header,
  and a scrollable SVG viewport containing the tree, gridlines, and
  metadata columns.

  Props are the values [[TreeContainer]] derives from app state;
  everything else is read directly via [[state/use-app-state]].

  Props:
  - `:tree`                - positioned root node
  - `:tips`                - flat vector of enriched leaf nodes
  - `:max-depth`           - maximum x-coordinate in the tree
  - `:node-distances`      - map of {leaf-name -> distance from the reference node}, or nil
  - `:reference-node-name` - name of the reference node, or nil
  - `:width-px`            - total available width in pixels
  - `:component-height-px` - total available height in pixels"
  [{:keys [tree tips max-depth node-distances reference-node-name
           width-px component-height-px]}]
  (let [{:keys [x-mult y-mult
                show-internal-markers show-distance-from-origin show-distance-from-node
                show-scale-gridlines show-pixel-grid align-leaf-labels
                scale-origin branch-length-mult scale-units-label
                col-spacing left-shift-px tree-metadata-gap-px
                metadata-rows active-cols
                metadata-panel-collapsed metadata-panel-height
                selected-ids highlights active-reference-node-id
                color-by-enabled? color-by-field color-by-palette color-by-type-override
                legend-pos legend-collapsed? legend-labels legend-visible?]} (state/use-app-state)

        ;; Dynamic layout math
        current-x-scale (if (pos? max-depth)
                          (* (/ (- width-px 400) max-depth) x-mult)
                          1)
        ;; Branch-length multiplier for display: scales tick labels and distance
        ;; labels without affecting pixel positions.
        bl-mult           (or branch-length-mult 1)
        effective-max-depth (* max-depth bl-mult)
        effective-x-scale   (/ current-x-scale bl-mult)
        tree-end-x      (+ (* max-depth current-x-scale) (:label-buffer LAYOUT))
        metadata-start-x (+ (:svg-padding-x LAYOUT)
                            tree-end-x
                            (:metadata-gap LAYOUT)
                            (or tree-metadata-gap-px 0))
        left-shift      (or left-shift-px 0)
        tree-height     (* (count tips) y-mult)
        legend-right-pad 12
        legend-right-edge (when (and legend-pos (number? (:x legend-pos)))
                            (+ (:x legend-pos) legend-width legend-right-pad))
        col-gaps        (uix/use-memo #(compute-col-gaps active-cols col-spacing) [active-cols col-spacing])
        base-svg-width  (+ metadata-start-x
                           (reduce + 0 (map :width active-cols))
                           (reduce + 0 col-gaps)
                           (max 0 left-shift)
                           100)
        svg-width       (max base-svg-width (or legend-right-edge 0))

        color-by-map (uix/use-memo
                      (fn []
                        (when (and color-by-enabled? color-by-field (seq tips))
                          (color/build-color-map tips color-by-field color-by-palette color-by-type-override)))
                      [color-by-enabled? color-by-field color-by-palette color-by-type-override tips])
        merged-highlights (uix/use-memo #(merge (or color-by-map {}) (or highlights {})) [color-by-map highlights])

        field-keys (into #{} (map :key) active-cols)
        legend-field (when (contains? field-keys color-by-field) color-by-field)
        field-label (when legend-field
                      (some (fn [{:keys [key label]}]
                              (when (= key legend-field) label))
                            active-cols))
        legend-auto (uix/use-memo
                     (fn []
                       (when (and color-by-enabled? legend-field (seq tips))
                         (color/build-legend tips legend-field color-by-palette color-by-type-override)))
                     [color-by-enabled? legend-field color-by-palette color-by-type-override tips])
        {:keys [sections]} (uix/use-memo
                            (fn []
                              (color/build-legend-sections legend-auto field-label highlights legend-labels))
                            [legend-auto field-label highlights legend-labels])
        legend-sections sections
        show-legend? (boolean legend-visible?)

        ;; Height of the viewport area below the sticky header
        [visible-height set-visible-height!] (uix/use-state 0)
        canvas-height (+ tree-height 100)
        legend-layout (when show-legend?
                        (legend-placement {:canvas-height canvas-height
                                           :visible-height visible-height
                                           :legend-height (legend-height legend-sections legend-collapsed?)
                                           :y (:y legend-pos)}))
        svg-height (or (:svg-height legend-layout) canvas-height)

        _auto-show-legend
        (uix/use-effect
         (fn []
           (when (and (not legend-visible?)
                      (seq legend-sections)
                      (nil? legend-pos))
             (state/set-value! :legend-visible? true)))
         [legend-visible? legend-sections legend-pos])

        ;; Layout refs for sizing the metadata panel
        viewport-ref         (uix/use-ref nil)
        [panel-max-height set-panel-max-height!] (uix/use-state 250)

        ;; Refs to access latest values in the resize listener without changing callback identity
        metadata-panel-collapsed-ref (uix/use-ref metadata-panel-collapsed)
        metadata-panel-height-ref    (uix/use-ref metadata-panel-height)

        ;; Keep refs in sync with state
        _sync-collapsed-ref
        (uix/use-effect
         (fn [] (reset! metadata-panel-collapsed-ref metadata-panel-collapsed))
         [metadata-panel-collapsed])

        _sync-height-ref
        (uix/use-effect
         (fn [] (reset! metadata-panel-height-ref metadata-panel-height))
         [metadata-panel-height])

        ;; Toggle a single leaf in/out of selected-ids
        toggle-selection (uix/use-callback
                          (fn [leaf-name]
                            (state/update-value! :selected-ids
                                                 (fn [ids]
                                                   (if (contains? ids leaf-name)
                                                     (disj ids leaf-name)
                                                     (conj ids leaf-name)))))
                          [])

        ;; Toggle subtree selection: if any selected, clear all; else select all
        select-subtree (uix/use-callback
                        (fn [node]
                          (let [leaf-names (:leaf-names node)]
                            (when (seq leaf-names)
                              (state/update-value! :selected-ids
                                                   (fn [ids]
                                                     (if (some ids leaf-names)
                                                       (reduce disj ids leaf-names)
                                                       (into ids leaf-names)))))))
                        [])

        ;; Update a single cell in metadata-rows when the grid is edited
        handle-cell-edited (uix/use-callback
                            (fn [id-value field-kw new-value]
                              (let [id-key (-> active-cols first :key)]
                                (state/update-value! :metadata-rows
                                                     (partial mapv (fn [row]
                                                                     (if (= (get row id-key) id-value)
                                                                       (assoc row field-kw new-value)
                                                                       row))))))
                            [active-cols])

        ;; Stable callback that reads latest values from refs
        update-panel-max-height
        (uix/use-callback
         (fn []
           (when-let [^js el @viewport-ref]
             (let [viewport-height (.-height (.getBoundingClientRect el))
                   sticky-height (:header-height LAYOUT)
                   collapsed? @metadata-panel-collapsed-ref
                   current-height @metadata-panel-height-ref
                   current-panel-height (if collapsed? 0 (or current-height 0))
                   next-max (max 0 (+ current-panel-height (- viewport-height sticky-height)))]
               (set-panel-max-height! next-max))))
         [])

        ;; Register resize listener once on mount
        _panel-max-effect
        (uix/use-effect
         (fn []
           (update-panel-max-height)
           (let [on-resize (fn [_] (update-panel-max-height))]
             (.addEventListener js/window "resize" on-resize)
             (fn []
               (.removeEventListener js/window "resize" on-resize))))
         [update-panel-max-height])

        ;; Re-calculate when active-cols changes (affects layout)
        _recalc-on-cols-change
        (uix/use-effect
         (fn [] (update-panel-max-height))
         [active-cols update-panel-max-height])

        svg-ref                (uix/use-ref nil)

        ;; Track the visible height as the window or the panels below resize
        _visible-height-effect
        (uix/use-effect
         (fn []
           (let [^js viewport @viewport-ref
                 measure (fn []
                           (when-let [^js svg @svg-ref]
                             (let [svg-top (+ (- (.-top (.getBoundingClientRect svg))
                                                 (.-top (.getBoundingClientRect viewport)))
                                              (.-scrollTop viewport))]
                               (set-visible-height! (max 0 (js/Math.floor (- (.-clientHeight viewport) svg-top)))))))
                 observer (js/ResizeObserver. measure)]
             (.observe observer viewport)
             (fn [] (.disconnect observer))))
         [])

        ;; ---- Box (lasso) selection state ----
        [drag-rect set-drag-rect!] (uix/use-state nil) ;; {:x1 :y1 :x2 :y2} during drag

        handle-svg-mousedown
        (fn [^js e]
          (when (and (zero? (.-button e))
                     ;; Don't hijack clicks on interactive leaf elements
                     (not (#{"circle" "text"} (.-tagName (.-target e)))))
            (when-let [^js svg @svg-ref]
              (when-let [[sx sy] (util/client->svg svg (.-clientX e) (.-clientY e))]
                (let [shift?  (.-shiftKey e)
                      on-move (fn [^js me]
                                (when-let [[mx my] (util/client->svg svg (.-clientX me) (.-clientY me))]
                                  (set-drag-rect! {:x1 sx :y1 sy :x2 mx :y2 my})))
                      on-up   (fn on-up-fn [^js ue]
                                (when-let [[ex ey] (util/client->svg svg (.-clientX ue) (.-clientY ue))]
                                  (let [dx (- ex sx)
                                        dy (- ey sy)]
                                    (when (> (+ (js/Math.abs dx) (js/Math.abs dy)) drag-threshold)
                                      (let [hit-ids (tree/leaves-in-rect
                                                     tips
                                                     {:min-x (min sx ex) :max-x (max sx ex)
                                                      :min-y (min sy ey) :max-y (max sy ey)}
                                                     current-x-scale y-mult
                                                     (:svg-padding-x LAYOUT) (:svg-padding-y LAYOUT)
                                                     left-shift)]
                                        (if shift?
                                          (state/update-value! :selected-ids into hit-ids)
                                          (state/set-value! :selected-ids hit-ids))))))
                                (set-drag-rect! nil)
                                (.removeEventListener js/document "mousemove" on-move)
                                (.removeEventListener js/document "mouseup" on-up-fn))]
                  (.addEventListener js/document "mousemove" on-move)
                  (.addEventListener js/document "mouseup" on-up))))))]

    ($ :div {:style {:display "flex"
                     :flex-direction "column"
                     :height (if component-height-px
                               (str component-height-px "px")
                               "calc(100vh - var(--phylo-top-offset, 0px))")
                     :padding-bottom "20px"
                     :box-sizing "border-box"}}

;; Toolbar
       ($ Toolbar)

       ;; Scrollable viewport
       ($ :div {:ref viewport-ref
                :style {:flex "1" :overflow "auto" :position "relative" :border-bottom "2px solid #dee2e6"}}
          ($ StickyHeader {:columns active-cols
                           :start-offset metadata-start-x
                           :col-spacing col-spacing
                           :max-depth effective-max-depth
                           :x-scale effective-x-scale
                           :scale-origin scale-origin
                           :left-shift-px left-shift-px
                           :tree-metadata-gap-px tree-metadata-gap-px
                           :set-left-shift-px! (state/setter :left-shift-px)
                           :set-tree-metadata-gap-px! (state/setter :tree-metadata-gap-px)
                           :set-active-cols! (state/setter :active-cols)
                           :width svg-width})

          ($ :svg {:id "phylo-svg"
                   :ref svg-ref
                   :width svg-width
                   :height svg-height
                   :on-mouse-down handle-svg-mousedown
                   :style {:display "block" ;; no inline baseline gap below the SVG
                           :cursor (when drag-rect "crosshair")}}
             ($ :g {:transform (str "translate(" left-shift ", 0)")}
                ;; Scale bar + reference label, both inside the padded group so
                ;; they share the same x/y coordinate space.
                ($ :g {:transform (str "translate(" (:svg-padding-x LAYOUT) ", " (:svg-padding-y LAYOUT) ")")}
                   ($ ScaleBar {:max-depth effective-max-depth
                                :x-scale effective-x-scale
                                :scale-origin scale-origin
                                :scale-units-label scale-units-label})
                   ;; Reference node context label — positioned at the midpoint
                   ;; between scale-bar-line-y and tree y=0, so it always sits
                   ;; in the gap between the bar line and the first leaf.
                   ;; Rendered in SVG so it appears in SVG and HTML exports.
                   (when (and show-distance-from-node active-reference-node-id)
                     ($ :text {:x 0
                               :y (/ (:scale-bar-line-y LAYOUT) 2)
                               :dominant-baseline "central"
                               :style {:font-family "monospace"
                                       :font-size "10px"
                                       :fill "#666"}}
                        (str "Leaf node distances from: "
                             (if (and reference-node-name (not (str/blank? reference-node-name)))
                               reference-node-name
                               "(internal node)")))))

;; Debugging pixel grid
                (when show-pixel-grid
                  ($ PixelGrid {:width svg-width :height svg-height :spacing 50}))

                ;; Scale gridlines
                (when show-scale-gridlines
                  ($ :g {:transform (str "translate(" (:svg-padding-x LAYOUT) ", " (:svg-padding-y LAYOUT) ")")}
                     ($ ScaleGridlines {:max-depth effective-max-depth
                                        :x-scale effective-x-scale
                                        :tree-height tree-height
                                        :scale-origin scale-origin})))

                ;; The tree itself
                ($ PhylogeneticTree {:tree tree
                                     :x-scale current-x-scale
                                     :y-scale y-mult
                                     :show-internal-markers show-internal-markers
                                     :show-distance-from-origin show-distance-from-origin
                                     :scale-origin scale-origin
                                     :max-depth max-depth
                                     :branch-length-mult bl-mult
                                     :node-distances node-distances
                                     :marker-radius (:node-marker-radius LAYOUT)
                                     :marker-fill (:node-marker-fill LAYOUT)
                                     :highlights merged-highlights
                                     :selected-ids selected-ids
                                     :active-reference-node-id active-reference-node-id
                                     :set-active-reference-node-id! (state/setter :active-reference-node-id)
                                     :on-toggle-selection toggle-selection
                                     :on-select-subtree select-subtree
                                     :align-leaf-labels align-leaf-labels})

                ;; Metadata columns
                (when (seq active-cols)
                  ($ MetadataTable {:active-cols active-cols
                                    :tips tips
                                    :start-offset metadata-start-x
                                    :y-scale y-mult
                                    :col-spacing col-spacing})))

             ;; Drag-select rectangle overlay
             (when drag-rect
               (let [{:keys [x1 y1 x2 y2]} drag-rect]
                 ($ :rect {:x (min x1 x2)
                           :y (min y1 y2)
                           :width  (js/Math.abs (- x2 x1))
                           :height (js/Math.abs (- y2 y1))
                           :fill "rgba(70, 130, 180, 0.15)"
                           :stroke "rgba(70, 130, 180, 0.6)"
                           :stroke-width 1
                           :stroke-dasharray "4 2"
                           :pointer-events "none"})))

             (when show-legend?
               ($ FloatingLegend {:svg-ref svg-ref
                                  :svg-width svg-width
                                  :max-y (:max-y legend-layout)
                                  :title "Legend"
                                  :sections legend-sections
                                  :position (when legend-pos
                                              (assoc legend-pos :y (:y legend-layout)))
                                  :set-position! (state/setter :legend-pos)
                                  :collapsed? legend-collapsed?
                                  :set-collapsed! (state/setter :legend-collapsed?)
                                  :labels legend-labels
                                  :set-labels! (state/setter :legend-labels)
                                  :on-close (fn [] (state/set-value! :legend-visible? false))}))))

       ;; Selection bar (above the grid)
       ($ SelectionBar {:max-panel-height panel-max-height})

       ;; Metadata grid (AG-Grid) in resizable bottom panel
       (when (and (seq active-cols) (not metadata-panel-collapsed))
         ($ ResizablePanel {:height metadata-panel-height
                            :initial-height 250
                            :min-height 0
                            :max-height panel-max-height
                            :on-height-change (fn [new-h]
                                                (swap! state/!state assoc
                                                       :metadata-panel-height new-h
                                                       :metadata-panel-last-drag-height new-h))}
            ($ MetadataGrid {:metadata-rows metadata-rows
                             :active-cols active-cols
                             :tips tips
                             :selected-ids selected-ids
                             :on-cols-reordered (state/setter :active-cols)
                             :on-selection-changed (state/setter :selected-ids)
                             :on-cell-edited handle-cell-edited}))))))

(defui EmptyState
  "Placeholder shown when no tree is loaded.
  Displays a centered message with the app header and toolbar."
  [{:keys [component-height-px]}]
  ;; TODO: eliminate redundancy between this component and the normal UI
  ($ :div {:style {:display "flex"
                   :flex-direction "column"
                   :height (if component-height-px
                             (str component-height-px "px")
                             "calc(100vh - var(--phylo-top-offset, 0px))")
                   :box-sizing "border-box"}}
     ;; Toolbar
     ($ Toolbar)
     ;; Empty-state message
     ($ :div {:style {:flex "1"
                      :display "flex"
                      :flex-direction "column"
                      :align-items "center"
                      :justify-content "center"
                      :color "#8893a2"
                      :font-family "-apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif"}}

        ;; TODO: factor this out into a component
        ($ :svg {:width 80 :height 80 :viewBox "0 0 24 24"
                 :fill "none" :stroke "#c0c8d4" :stroke-width 1.2
                 :stroke-linecap "round" :stroke-linejoin "round"
                 :style {:margin-bottom "16px"}}
           ;; Simple tree/branch icon
           ($ :line {:x1 12 :y1 20 :x2 12 :y2 10})
           ($ :line {:x1 12 :y1 10 :x2 6  :y2 4})
           ($ :line {:x1 12 :y1 10 :x2 18 :y2 4})
           ($ :line {:x1 6  :y1 4  :x2 3  :y2 1})
           ($ :line {:x1 6  :y1 4  :x2 9  :y2 1})
           ($ :line {:x1 18 :y1 4  :x2 15 :y2 1})
           ($ :line {:x1 18 :y1 4  :x2 21 :y2 1}))
        ($ :p {:style {:font-size "16px"
                       :font-weight 500
                       :margin "0 0 6px"
                       :color "#5a6577"}}
           "No tree loaded")
        ($ :p {:style {:font-size "13px"
                       :margin 0}}
           "Load a Newick file using the toolbar above."))))

(defui TreeContainer
  "Derives display data from app state and renders [[TreeViewer]].

  Positions the tree via [[tree/position-tree]] and joins metadata onto
  its leaves via [[tree/enrich-leaves]]. The stages are memoized
  separately so that metadata changes don't recompute the layout.
  When no tree is loaded, renders [[EmptyState]] instead.

  Props:
  - `:width-px`            - total available width in pixels
  - `:component-height-px` - total available height in pixels (optional)"
  [{:keys [width-px component-height-px]}]
  (let [{:keys [metadata-rows active-cols branch-length-mult
                show-distance-from-node active-reference-node-id]
         parsed-tree :tree} (state/use-app-state)

        ;; Stage 1: layout
        {:keys [tree max-depth]
         raw-tips :tips}
        (uix/use-memo
         (fn [] (when parsed-tree (tree/position-tree parsed-tree)))
         [parsed-tree])

        ;; Stage 2: join metadata onto leaves
        tips (uix/use-memo
              (fn [] (when raw-tips
                       (tree/enrich-leaves raw-tips metadata-rows active-cols)))
              [raw-tips metadata-rows active-cols])

        ;; Stage 3: distances from the ctrl-clicked reference node to all leaves.
        ;; nil when the toggle is off or no reference node is set.
        reference-node-id (when show-distance-from-node active-reference-node-id)
        node-distances
        (uix/use-memo
         (fn []
           (when (and reference-node-id tree)
             (reduce (fn [acc {:keys [name id]}]
                       (if-let [d (tree/distance-between tree reference-node-id id)]
                         (assoc acc name (* d branch-length-mult))
                         acc))
                     {}
                     raw-tips)))
         [reference-node-id tree raw-tips branch-length-mult])

        reference-node-name
        (when (and reference-node-id tree)
          (tree/node-name tree reference-node-id))]
    (if tree
      ($ TreeViewer {:tree tree
                     :tips tips
                     :max-depth max-depth
                     :node-distances node-distances
                     :reference-node-name reference-node-name
                     :width-px width-px
                     :component-height-px component-height-px})
      ($ EmptyState {:component-height-px component-height-px}))))
