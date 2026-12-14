(ns dk.cst.dannet.web.ui.sparql
  "Components for a SPARQL query editor and SPARQL query results."
  (:require [clojure.string :as str]
            [dk.cst.dannet.prefix :as prefix :refer [url-encode]]
            [dk.cst.dannet.shared :as shared]
            [dk.cst.dannet.web.i18n :as i18n]
            [dk.cst.dannet.web.app :as app]
            [dk.cst.dannet.web.ui.error :as error]
            [dk.cst.dannet.web.ui.form :as form]
            [rum.core :as rum]
            [dk.cst.dannet.web.ui.rdf :as rdf]
            [dk.cst.dannet.web.ui.table :as table]
            #?(:cljs [dk.cst.dannet.web.ui.codemirror :as cm])))

(def page-sizes
  [10 20 50 100])

(def default-page-size
  10)

(defn- query-has-limit?
  "Heuristic check for an explicit SPARQL LIMIT clause in `s`."
  [s]
  (boolean (re-find #"\blimit\s+\d+" (str/lower-case (or s "")))))

;; Shared reference to the active CM6 EditorView, used by `on-submit` and
;; `normalize-query!` which operate outside the Rum component lifecycle.
#?(:cljs (defonce ^:private *editor-view (atom nil)))

;; The anomaly that the server found in the query of the editor, or nil. It
;; is set outside the Rum component lifecycle too, when a query is validated.
(defonce *invalid (atom nil))

(defn- sparql-href
  "A link to the SPARQL page for the query in `input` and its options, plus
  the extra query `params` as [k v] pairs, e.g. the limit and offset."
  [{:keys [query inference distinct enrichment timeout]} params]
  (->> (concat [[:query query]]
               params
               [[:inference inference]
                [:distinct distinct]
                [:enrichment enrichment]
                [:timeout timeout]])
       (keep (fn [[k v]]
               (when (some? v)
                 (str (name k) "=" (url-encode (str v))))))
       (str/join "&")
       (str prefix/sparql-path "?")))

(defn- anomaly-message
  "The message of the `anomaly` of a query in the language of a reader with
  `languages`, which opens to show its details, e.g. what the parser said."
  [languages {:keys [message details] :as anomaly}]
  (error/message :error
                 (i18n/localize languages message)
                 (some-> details (str/trim))))

(defn- mark-query!
  "Mark the query in the editor `view` as invalid, with the `anomaly` that
  the server found in it, or as valid when there is none."
  [view anomaly]
  #?(:cljs (cm/set-invalid! view (some? anomaly)))
  (reset! *invalid anomaly))

(defn- set-page-size-disabled!
  "Toggle the page-size `<select>` `disabled` state inside `form`."
  [form disabled?]
  #?(:cljs
     (when-let [sel (.querySelector form "select[name=limit]")]
       (set! (.-disabled sel) disabled?))))

(defn- validate-query!
  "Validate the current query via the noop endpoint.

  Read the query from the CM6 editor, send it to the server for parsing.
  On success, clear any error state and return a js/Promise resolving to
  the normalized query string. On error, show the error and return nil."
  [form]
  #?(:cljs
     (when-let [view @*editor-view]
       (when-let [query (not-empty (cm/get-doc view))]
         (-> (app/fetch! prefix/sparql-path {:query-params {:query query
                                                            :noop  true}})
             ;; There is no response when a newer validation aborted this one.
             (.then (fn [response]
                      (when-let [{:keys [data]} (:body response)]
                        (app/clear-current-fetch prefix/sparql-path)
                        (if-let [nq (:normalized-query data)]
                          (do
                            (mark-query! view nil)
                            (form/set-submit-disabled! form false)
                            nq)
                          (do
                            (mark-query!
                              view
                              (or (:anomaly data)
                                  {:message {:da "Forespørgslen er ugyldig."
                                             :en "The query is invalid."}}))
                            (form/set-submit-disabled! form true)
                            nil)))))
             (.catch (fn [_]
                       (app/clear-current-fetch prefix/sparql-path)
                       nil)))))))

(defn- normalize-query!
  "Validate and format the current query.

  On success, replace the editor content with the normalized query.
  On error, mark the editor as invalid."
  []
  #?(:cljs
     (when-let [form (some-> @*editor-view .-dom (.closest "form"))]
       (some-> (validate-query! form)
               (.then (fn [nq]
                        (when (and nq @*editor-view)
                          (cm/set-doc! @*editor-view (str/trim nq))
                          (cm/fold-all! @*editor-view))))))))

(defn- on-submit
  "Validate the SPARQL query before submitting `e` form.

  On success, sync the query to the hidden input and submit.
  On parse error, mark the editor invalid."
  [e]
  #?(:cljs
     (let [form (.-target e)]
       (.preventDefault e)
       (when (.checkValidity form)
         (some-> (validate-query! form)
                 (.then (fn [nq]
                          (when nq
                            ;; Write the normalized query to the hidden input
                            ;; so that form/submit-form picks it up correctly.
                            (when-let [el (.getElementById
                                            js/document
                                            "sparql-query-hidden")]
                              (set! (.-value el) nq))
                            (form/submit-form form)))))))))

(def basic-select-query
  "SELECT  *\nWHERE\n  { ?subject  ?predicate  ?object }")

(defn- init-editor!
  "Mount a CM6 editor inside the component's .cm-wrapper div."
  [state]
  #?(:cljs
     (let [dom-node (rum/dom-node state)
           cm-div   (.querySelector dom-node ".cm-wrapper")
           hidden   (.querySelector dom-node "#sparql-query-hidden")
           view     (cm/create-editor!
                      cm-div (.-value hidden)
                      (fn [doc]
                        ;; Keep the hidden input in sync so the form always
                        ;; has the current query for submission.
                        (set! (.-value hidden) doc)
                        (when-let [v @*editor-view]
                          (mark-query! v nil)
                          (when-let [form (.closest (.-dom v) "form")]
                            (form/set-submit-disabled! form false)
                            ;; An explicit LIMIT overrides the page-size
                            ;; selector, so disable it whenever one is present.
                            (set-page-size-disabled!
                              form (query-has-limit? doc))))))
           [{:keys [input normalized-query]}] (:rum/args state)
           url-query (or normalized-query (:query input))]
       (reset! *editor-view view)
       (cm/focus! view)
       (assoc state ::view view ::url-query url-query))
     :clj state))

(defn- teardown-editor!
  "Destroy the CM6 editor and clear the shared atom."
  [state]
  #?(:cljs
     (do
       (when-let [view (::view state)]
         (cm/destroy-editor! view)
         (reset! *editor-view nil)
         (reset! *invalid nil))
       (dissoc state ::view))
     :clj state))

;; TODO: sync-editor! currently also fires after Execute, replacing the editor
;;       content with the normalized query from the URL. Ideally it should only
;;       sync on back/forward navigation, not after form submission.
(defn- sync-editor!
  "Sync the CM6 editor content when the URL query changes (e.g. back/forward)."
  [state]
  #?(:cljs
     (if-let [view (::view state)]
       (let [[{:keys [input normalized-query]}] (:rum/args state)
             url-query (or normalized-query (:query input))]
         (if (and url-query (not= url-query (::url-query state)))
           (do (cm/set-doc! view (str/trim url-query))
               (cm/fold-all! view)
               (assoc state ::url-query url-query))
           state))
       state)
     :clj state))

;; NOTE: :did-update syncs the editor content when the query in the URL changes
;; (e.g. via back/forward navigation). The form must NOT have a React :key,
;; since a key change would destroy the CM6 DOM without triggering a Rum remount
;; (Rum lifecycle is tied to the component, not its inner elements).
(def ^:private codemirror-mixin
  {:did-mount    init-editor!
   :did-update   sync-editor!
   :will-unmount teardown-editor!})

(rum/defc editor-controls
  "Form controls for how to run `query-value`, set from the `input` in `opts`:
  page size, data source, timeout, distinct rows and label enrichment."
  [{:keys [languages input limit] :as opts} query-value]
  (let [limit-in-query? (query-has-limit? query-value)
        current-limit   (if limit-in-query?
                          default-page-size
                          (or limit default-page-size))
        ;; Checked on a fresh page. After a submit, an unchecked box is missing
        ;; from the URL, so a missing param means unchecked.
        distinct?       (if (:query input)
                          (= (:distinct input) "true")
                          true)
        enrichment?     (if (:query input)
                          (= (:enrichment input) "true")
                          true)]
    ;; The controls take their values from the input when they mount, so
    ;; they mount again for each new input, e.g. the next page.
    [:div.sparql-editor__controls {:key (hash input)}
     [:label.page-size-select
      {:title (if limit-in-query?
                (i18n/da-en languages
                  "Forespørgslens egen LIMIT har forrang"
                  "The query's own LIMIT takes precedence")
                (i18n/da-en languages
                  "Antal resultater pr. side"
                  "Number of results per page"))}
      (i18n/da-en languages "Resultater " "Results ")
      [:select {:name          "limit"
                :default-value (str current-limit)
                :disabled      limit-in-query?}
       (for [n page-sizes]
         [:option {:key n :value (str n)} (str n)])]]
     [:label.model-select
      {:title (i18n/da-en languages
                "Vælg om forespørgslen køres mod rå eller logisk afledt data"
                "Choose whether to query raw or logically inferred data")}
      (i18n/da-en languages "Kilde " "Source ")
      [:select {:name          "inference"
                :default-value (get #{"true" "false"} (:inference input)
                                    "auto")}
       [:option {:value "auto"}
        "Auto"]
       [:option {:value "false"}
        (i18n/da-en languages "Rå" "Raw")]
       [:option {:value "true"}
        (i18n/da-en languages "Afledt" "Inferred")]]]
     [:label.timeout-select
      {:title (i18n/da-en languages
                "Maks timeout i sekunder"
                "Max timeout in seconds")}
      (i18n/da-en languages "Tid " "Time ")
      ;; TODO: switch to type=text with inputtype=numeric for more precise styling
      [:input (cond-> {:type          "number"
                       :name          "timeout"
                       :min           "1"
                       :step          "1"
                       :placeholder   "30"
                       :default-value (:timeout input)}
                (not shared/development?)
                (assoc :max "30"))]]
     [:label.distinct-select
      {:title (i18n/da-en languages
                "Fjern duplikerede rækker fra resultatet"
                "Remove duplicate rows from the result")}
      (i18n/da-en languages "Fjern dubletter " "No duplicates ")
      [:input {:type            "checkbox"
               :name            "distinct"
               :value           "true"
               :default-checked distinct?}]]
     [:label.enrichment-select
      {:title (i18n/da-en languages
                "Tilføj menneskelæsbare etiketter til ressourcer i resultatet"
                "Add human-readable labels to resources in the result")}
      (i18n/da-en languages "Beriget " "Enriched ")
      [:input {:type            "checkbox"
               :name            "enrichment"
               :value           "true"
               :default-checked enrichment?}]]]))

(rum/defc invalid-query < rum/reactive
  "What is wrong with the query in the editor, for a reader with
  `languages`: the message of the anomaly that the server last found in it
  (see anomaly-message), or nothing. It is a live region, so a screen reader
  says the message when it comes."
  [languages]
  [:div {:aria-live "polite"}
   (some->> (rum/react *invalid)
            (anomaly-message languages))])

(rum/defcs editor < codemirror-mixin
  "SPARQL query editor with page size selector."
  [state {:keys [languages input normalized-query] :as opts}]
  (let [query-value (str/trim (or normalized-query
                                  (:query input)
                                  basic-select-query))]
    [:form.sparql-editor
     {:action    prefix/sparql-path
      :on-submit on-submit
      :method    "get"}
     [:div.sparql-editor__input
      ;; The .cm-wrapper div is populated by codemirror-mixin on :did-mount.
      ;; The hidden input carries the query value for form submission; the CM6
      ;; update listener keeps it in sync.
      [:div.cm-wrapper]
      [:input {:type  "hidden"
               :name  "query"
               :id    "sparql-query-hidden"
               :value query-value}]
      [:div.sparql-editor__buttons
       [:input {:type      "submit"
                :tab-index "-1"
                :title     (i18n/da-en languages
                             "Send SPARQL-forespørgslen"
                             "Send the SPARQL query")
                :value     (i18n/da-en languages
                             "Eksekvér"
                             "Execute")}]
       [:button.format-btn
        {:type     "button"
         :title    (i18n/da-en languages
                     "Formatér og validér forespørgslen"
                     "Format and validate the query")
         :on-click normalize-query!}
        (i18n/da-en languages "Formatér" "Format")]]]
     (invalid-query languages)
     [:input {:type "hidden" :name "offset" :value "0"}]
     ;; TODO: progress meter also displays on normal fetches, e.g. entity, fix!
     #_[:div.sparql-progress]
     (editor-controls opts query-value)]))

(rum/defc result-table
  "Display SPARQL SELECT results as a table with RDF-aware components."
  [{:keys [result-vars limit offset blank-nodes] :as opts} rows]
  (let [cols         (or result-vars (-> rows first keys))
        display-rows (if limit
                       (take limit rows)
                       rows)
        offset'      (or offset 0)
        opts'        (assoc opts :table-component table/node-table)]
    [:table.sparql-results
     [:thead
      [:tr
       [:th.sparql-results__count "#"]
       (for [col cols]
         [:th {:key col} (name col)])]]
     [:tbody
      (for [[i row] (map-indexed vector display-rows)]
        [:tr {:key i}
         [:td.sparql-results__count (+ offset' (inc i))]
         (for [col cols]
           (let [v (get row col)]
             [:td {:key col}
              [:div.sparql-results__cell
               ;; Blank nodes in SPARQL rows are bare symbols; their entity maps
               ;; arrive separately in :blank-nodes (see q/collect-blank-nodes).
               (if-let [m (and (symbol? v) (get blank-nodes v))]
                 (rdf/blank-node opts' m)
                 (if (keyword? v)
                   (rdf/resource-hyperlink v opts')
                   (rdf/transform-val v opts')))]]))])]]))


(rum/defc pagination
  "Previous/next page controls for SPARQL results. In auto mode, the other
  pages run on the model that this one ran on."
  [{:keys [languages input limit offset has-more? sparql-result inference?]
    :as   opts}]
  (let [limit'  (or limit default-page-size)
        offset' (or offset 0)
        prev?   (pos? offset')
        next?   has-more?
        input   (cond-> input
                  (not (#{"true" "false"} (:inference input)))
                  (assoc :inference (str (boolean inference?))))]
    (when (and (:query input) (or prev? next?))
      [:nav.sparql-pagination
       (if prev?
         [:a.sparql-pagination__prev
          {:href (sparql-href input [[:limit limit']
                                     [:offset (max 0 (- offset' limit'))]])}
          (i18n/da-en languages
            "← Forrige" "← Previous")]
         [:span.sparql-pagination__prev.disabled
          (i18n/da-en languages
            "← Forrige" "← Previous")])
       [:span.sparql-pagination__info
        (let [result-count (if (coll? sparql-result)
                             (count sparql-result)
                             0)
              shown        (min limit' result-count)]
          (str (inc offset') "–" (+ offset' shown)))]
       (if next?
         [:a.sparql-pagination__next
          {:href (sparql-href input [[:limit limit']
                                     [:offset (+ offset' limit')]])}
          (i18n/da-en languages
            "Næste →" "Next →")]
         [:span.sparql-pagination__next.disabled
          (i18n/da-en languages
            "Næste →" "Next →")])])))

(rum/defc result-notes
  "Notes on the SPARQL result in `opts`, e.g. whether it was served from the
  cache, and a link to download it as JSON."
  [{:keys [languages input form inference? cached? lookahead? limit offset]
    :as   opts}]
  [:aside.notes
   (when inference?
     (let [forced? (= (:inference input) "true")]
       [:p.note
        [:strong "∴ "]
        (if forced?
          (i18n/da-en languages
            "kan indeholde logisk afledt data"
            "may contain logically inferred data")
          (i18n/da-en languages
            "indeholder logisk afledt data"
            "contains logically inferred data"))]))
   (when cached?
     [:p.note
      [:strong "⧖ "]
      (i18n/da-en languages
        "resultatet blev hentet fra cachen"
        "result was served from cache")])
   (when (false? lookahead?)
     [:p.note
      [:strong "⊘ "]
      (if (= :select form)
        (i18n/da-en languages
          "paginering deaktiveret (indeholder LIMIT eller OFFSET)"
          "pagination disabled (contains LIMIT or OFFSET)")
        (i18n/da-en languages
          (str "ingen paginering for CONSTRUCT og DESCRIBE; højst "
               limit " løsninger")
          (str "no pagination for CONSTRUCT and DESCRIBE; at most "
               limit " solutions")))])
   (when (:query input)
     [:p.note
      [:strong "↓ "]
      (i18n/da-en languages
        "hent data som: "
        "download data as: ")
      [:a {:href     (sparql-href input [[:format "json"]
                                         [:limit limit]
                                         [:offset offset]])
           :type     "application/json"
           :title    "JSON"
           :download true}
       "JSON"]])])

(rum/defc output
  [{:keys [languages sparql-result anomaly lookahead?]
    :as   opts}]
  [:output {:aria-live "polite"}
   (cond
     ;; The result of an ASK query.
     (boolean? sparql-result)
     [:p.note [:strong (if sparql-result "⊤ " "⊥ ")]
      (if sparql-result
        (i18n/da-en languages "sandt" "true")
        (i18n/da-en languages "falsk" "false"))]

     (seq sparql-result)
     [:<>
      (result-table opts sparql-result)
      (when lookahead?
        (pagination opts))
      (result-notes opts)]

     sparql-result
     [:p.note [:strong "∅ "]
      (i18n/da-en languages
        "Ingen resultater."
        "No results.")]

     anomaly
     (anomaly-message languages anomaly))])
