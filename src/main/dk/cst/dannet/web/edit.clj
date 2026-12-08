(ns dk.cst.dannet.web.edit
  "The routes of the editor: what edit mode asks the server for besides the
  pages of the site (see dk.cst.dannet.web.resources). The editor is a
  preview, so the service only has these routes in development, except for
  the check, which it also has in production (see check-route).

  The pending changes are in the browser. Nothing here writes to the
  database. The work on a change file is limited in size and in time, and
  runs one at a time (see limited)."
  (:require [io.pedestal.http.route :refer [decode-query-part]]
            [dk.cst.theophrastus :as theo]
            [dk.cst.theophrastus.endpoint :as endpoint]
            [dk.cst.theophrastus.txn :as txn]
            [dk.cst.dannet.change :as change]
            [dk.cst.dannet.db.change :as db.change]
            [dk.cst.dannet.db.query :as q]
            [dk.cst.dannet.db.query.operation :as op]
            [dk.cst.dannet.db.search :as search]
            [dk.cst.dannet.db.shapes :as shapes]
            [dk.cst.dannet.editable :as editable]
            [dk.cst.dannet.entry :as entry]
            [dk.cst.dannet.prefix :as prefix]
            [dk.cst.dannet.shared :as shared]
            [dk.cst.dannet.web.edit.content :as content]
            [dk.cst.dannet.web.i18n :as i18n]
            [dk.cst.dannet.web.instance :as instance]
            [dk.cst.dannet.web.resources :as res]
            [dk.cst.dannet.web.response :as resp])
  (:import [java.io StringReader]
           [java.util.concurrent TimeoutException]))

(defn query-param
  "The query parameter `k` of the request in `ctx`, decoded."
  [ctx k]
  (some-> (get-in ctx [:request :query-params k]) (decode-query-part)))

(def ontological-types-ic
  "Every ontological type with its label, sorted by label, for the editor to
  search among in the browser."
  {:name  ::ontological-types
   :enter (fn [ctx]
            (assoc ctx
              :content
              {:ontological-types
               (->> (theo/q (:inference @instance/db) op/ontological-types)
                    (map (fn [{:syms [?t ?label]}]
                           {:rdf/about ?t :rdfs/label ?label}))
                    (sort-by (comp str :rdfs/label))
                    (vec))}))})

(defn prefix-lemmas
  "The string `s` and the first few words that the autocompletion has for
  it, i.e. words that start with `s`."
  [s]
  (->> (some-> (not-empty (shared/search-string s))
               (instance/autocomplete))
       (map #(if (vector? %) (first %) %))
       (take 10)
       (cons s)
       (distinct)))

(defn- prefix-synsets
  "The synsets in `g` of the words that start with the string `s`, as the
  search finds them: those of the word `s` itself first, then those of the
  first few words that the autocompletion has for `s`, 30 at most."
  [g s]
  (when-let [synsets (some->> (prefix-lemmas s)
                              (keep #(res/look-up-any-case g %))
                              (seq)
                              (reduce into))]
    (into (empty synsets) (take 30) synsets)))

(def synsets-ic
  "The synsets of the words that start with the lemma in the request, for
  the editor to choose between. A lemma with a single synset gives that
  synset, where the search page would go to its page."
  {:name  ::synsets
   :enter (fn [ctx]
            (let [lemma (query-param ctx :lemma)]
              (assoc ctx
                :content {:synsets (when (not-empty lemma)
                                     (prefix-synsets (:inference @instance/db)
                                                     lemma))})))})

(def words-ic
  "The words of DanNet that start with the lemma in the request, for the
  editor to choose between: the word that is the lemma itself first, then
  the first few words that the autocompletion has for it, 30 at most."
  {:name  ::words
   :enter (fn [ctx]
            (let [lemma (query-param ctx :lemma)]
              (assoc ctx
                :content
                {:words (when (not-empty lemma)
                          (let [{:keys [dataset inference]} @instance/db]
                            (->> (prefix-lemmas lemma)
                                 (search/words
                                   (theo/named-graph dataset prefix/dn-graph)
                                   inference)
                                 (take 30))))})))})

(def entry-ic
  "What the editor needs to show a new entry of the class in the request,
  given as a prefixed name: what it reads from the shapes and the schemas
  for the class (see content/editor-content), with the label of the class
  among the :entities."
  {:name  ::entry
   :enter (fn [ctx]
            (let [class (some-> (query-param ctx :class) (prefix/qname->kw))]
              (assoc ctx
                :content
                (when class
                  (update (content/editor-content #{class})
                          :entities merge
                          (q/resource-labels (:inference @instance/db)
                                             #{class}))))))})

(def removal-rules
  "What the rules of the editor say goes with an entry that is removed (see
  db.change/removal-parts): what a template links it to, e.g. the senses of
  a word, and the values that the build writes."
  (let [{:keys [entries derived derived-by-class]} editable/rules]
    {:links   (entry/links entries)
     :derived (into derived (mapcat val) derived-by-class)}))

(def removal-ic
  "What the editor needs to remove the entry in the request, given as a
  prefixed name: the parts that take it out of the dn: graph (see
  db.change/removal-parts), with the labels of the resources in them as
  :entities."
  {:name  ::removal
   :enter (fn [ctx]
            (let [id (some-> (query-param ctx :id) (prefix/qname->kw))
                  {:keys [dataset inference]} @instance/db
                  {:keys [orphans] :as removal}
                  (when id
                    (db.change/removal-parts
                      (theo/named-graph dataset prefix/dn-graph)
                      id
                      removal-rules))
                  parts   (cons removal (vals orphans))
                  triples (mapcat :triples parts)]
              (assoc ctx
                :content
                (when removal
                  (assoc removal
                    :entities (q/resource-labels
                                inference
                                (into (change/resources [{:retract triples}])
                                      (mapcat (comp keys :references))
                                      parts)))))))})

(def references-ic
  "How many triples of other entries point to each of the entries in the
  request, given as prefixed names with commas between them (see
  db.change/references), with the labels of the resources as :entities."
  {:name  ::references
   :enter (fn [ctx]
            (let [ids (some->> (query-param ctx :ids)
                               (re-seq #"[^,]+")
                               (map prefix/qname->kw))
                  {:keys [dataset inference]} @instance/db
                  counts (db.change/references
                           (theo/named-graph dataset prefix/dn-graph)
                           ids
                           removal-rules)]
              (assoc ctx
                :content
                {:references counts
                 :entities   (q/resource-labels
                               inference
                               (into (set (keys counts))
                                     (mapcat keys)
                                     (vals counts)))})))})

(def no-store-ic
  "Tell the browser not to keep the answer. An edit that is made from an
  answer has to be made from the data as it is now."
  {:name  ::no-store
   :leave (fn [ctx]
            (assoc-in ctx [:response :headers "Cache-Control"] "no-store"))})

(def changes-ic
  "The page that lists the pending changes of an editor. The changes are in
  the browser, so the page has no data of its own."
  {:name  ::changes
   :enter (fn [{:keys [request] :as ctx}]
            (let [languages (resp/request->languages request)]
              (assoc ctx
                :content {:languages languages}
                :page-meta {:title (i18n/da-en languages "Ændringer" "Changes")
                            :page  :changes})))})

(def max-bytes
  "The most bytes that the body of a request with a change file may hold.
  The changes that a check makes first are in the body too."
  (* 1024 1024))

(def time-limit
  "The most milliseconds that the work on a change file may take, with the
  wait for the thread."
  60000)

;; A check holds a copy of its changes in memory and validates on one
;; processor, and the host has two. So the work runs on one thread, and a few
;; calls can wait for it. A check stops at its deadline, which frees the
;; thread, so a wait is worth it, unlike in dk.cst.dannet.web.sparql.
(defonce executor
  (txn/executor 1 {:queue 4 :name "edit"}))

(def refusal-status
  "The status of the response when the work on a change file is :refused
  (see limited)."
  {:too-large 413
   :busy      503})

(defn limited
  "The value of `f` called with the text of the body of the Ring `request`
  (see endpoint/body-text) and a deadline, on the thread of the executor.
  The deadline is the time, in milliseconds, at which time-limit is up.

  Returns a map of why the work was :refused when it wasn't done: :too-large
  when the body holds more than max-bytes, and :busy when the time is up or
  too many calls are waiting."
  [request f]
  (let [text     (endpoint/body-text request max-bytes)
        deadline (+ (System/currentTimeMillis) time-limit)]
    (if (= ::endpoint/too-large text)
      {:refused :too-large}
      (try
        (txn/with-hard-timeout executor time-limit (f text deadline))
        (catch TimeoutException _
          {:refused :busy})))))

(defn change-file
  "The EDN `text` of a change file as a map of its :changes and its :base,
  the changes that are made first, which only a text that is such a map
  has. Nil when the text isn't a change file, e.g. a body that isn't text."
  [text]
  (let [body     (when (string? text)
                   (try
                     (db.change/read-changes (StringReader. text))
                     (catch Exception _)))
        changes? #(and (vector? %) (every? map? %))
        {:keys [base changes] :as file} (if (map? body)
                                          body
                                          {:changes body})]
    (when (and (changes? changes) (or (nil? base) (changes? base)))
      file)))

(defn answered
  "The `ctx` with the `content` of an `answer`, and with the status of a
  refusal when the answer says that the work was :refused."
  [ctx {:keys [refused] :as answer} content]
  (cond-> (assoc ctx :content content)
    refused (assoc :response-status (refusal-status refused))))

(def retry-after-ic
  "Tell a client that was refused as busy when to ask again: after the
  longest that the work before its own can take."
  {:name  ::retry-after
   :leave (fn [ctx]
            (cond-> ctx
              (= 503 (get-in ctx [:response :status]))
              (assoc-in [:response :headers "Retry-After"]
                        (str (quot time-limit 1000)))))})

(def check-ic
  "What the editorial shapes say about the changes in the body of the
  request, an EDN text as a change file has it (see shapes/check-changes).
  The body can also be a map of the :changes and a :base of changes that
  are made first and aren't checked, e.g. the ones merged since the release.

  A change can break a rule of a resource that it doesn't name, e.g. one
  that refers to a removed resource. So the labels of the first hundred
  resources that the results are about come with them, as :entities. The
  work is limited (see limited), and a text that isn't a change file is
  answered with an :error."
  {:name  ::check
   :enter (fn [{:keys [request] :as ctx}]
            (let [{:keys [dataset inference]} @instance/db
                  check (limited
                          request
                          (fn [text deadline]
                            (if-let [{:keys [base changes]} (change-file text)]
                              (shapes/check-changes dataset base changes
                                                    deadline)
                              {:error "Not a change file"})))
                  about (into #{}
                              (comp (keep :focus-node)
                                    (filter keyword?)
                                    (distinct)
                                    (take 100))
                              (:results check))]
              (answered ctx check
                        {:check    check
                         :entities (q/resource-labels inference about)})))})

(def load-ic
  "The changes in the body of the request, the EDN text of a change file, as
  the pending :work of an editor (see db.change/pending), with the labels of
  their resources as :entities.

  A file with a change that can't be made to the data is answered with the
  :error and the :change, as the check answers. A text that isn't a change
  file only has the :error. The work is limited (see limited)."
  {:name  ::load
   :enter (fn [{:keys [request] :as ctx}]
            (let [{:keys [dataset inference]} @instance/db
                  g      (theo/named-graph dataset prefix/dn-graph)
                  answer (limited
                           request
                           (fn [text _]
                             (if-let [{:keys [changes]} (change-file text)]
                               (try
                                 (let [{:keys [changes nodes] :as work}
                                       (db.change/pending g changes)]
                                   {:work     work
                                    ;; a change to a blank node doesn't name
                                    ;; what holds it
                                    :entities (q/resource-labels
                                                inference
                                                (into (change/resources changes)
                                                      (mapcat (juxt :subject
                                                                    :property))
                                                      (vals nodes)))})
                                 (catch clojure.lang.ExceptionInfo e
                                   {:error  (ex-message e)
                                    :change (:change (ex-data e))}))
                               {:error "Not a change file"})))]
              (answered ctx answer answer)))})

(def check-route
  "The route of the check, which the service has in production too, so that
  a change file can be checked before it is accepted."
  [prefix/check-path
   :post [retry-after-ic
          res/media-type-negotiation-ic
          check-ic
          res/response-body-ic]
   :route-name ::check])

(def routes
  "The routes of the editor that the service only has in development, by the
  paths that the browser asks for (see dk.cst.dannet.prefix)."
  #{[prefix/ontological-types-path
     :get [res/media-type-negotiation-ic
           ontological-types-ic
           res/response-body-ic]
     :route-name ::ontological-types]

    [prefix/synsets-path
     :get [res/media-type-negotiation-ic
           synsets-ic
           res/response-body-ic]
     :route-name ::synsets]

    [prefix/words-path
     :get [res/media-type-negotiation-ic
           words-ic
           res/response-body-ic]
     :route-name ::words]

    [prefix/entry-path
     :get [res/media-type-negotiation-ic
           entry-ic
           res/response-body-ic]
     :route-name ::entry]

    [prefix/removal-path
     :get [no-store-ic
           res/media-type-negotiation-ic
           removal-ic
           res/response-body-ic]
     :route-name ::removal]

    [prefix/references-path
     :get [no-store-ic
           res/media-type-negotiation-ic
           references-ic
           res/response-body-ic]
     :route-name ::references]

    [prefix/changes-path
     :get [res/negotiation-ic
           changes-ic
           res/response-body-ic]
     :route-name ::changes]

    [prefix/load-path
     :post [retry-after-ic
            res/media-type-negotiation-ic
            load-ic
            res/response-body-ic]
     :route-name ::load]})
