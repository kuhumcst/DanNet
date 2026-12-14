(ns dk.cst.dannet.web.edit
  "The routes of the editor: what edit mode asks the server for besides the
  pages of the site (see dk.cst.dannet.web.resources). Only a site with the
  editor has these routes (see instance/editor?), except for the check,
  which every site has (see check-route).

  The pending changes are in the browser. Nothing here writes to the
  database. The work on a change file is limited in size and in time, and
  runs one at a time (see limited).

  Every route answers from the view that an editor works from, the release
  with the merged changes on top, whether the browser is in edit mode or
  not (see instance/editor-view)."
  (:require [io.pedestal.http.route :refer [decode-query-part]]
            [taoensso.telemere :as t]
            [dk.cst.theophrastus :as theo]
            [dk.cst.theophrastus.endpoint :as endpoint]
            [dk.cst.theophrastus.txn :as txn]
            [dk.cst.dannet.change :as change]
            [dk.cst.dannet.db.bootstrap :as bootstrap]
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
  (:import [java.util.concurrent TimeoutException]))

(defn query-param
  "The query parameter `k` of the request in `ctx`, decoded."
  [ctx k]
  (some-> (get-in ctx [:request :query-params k]) (decode-query-part)))

(defn- editor-db
  "The db map of the view that an editor works from."
  []
  @(:db (instance/editor-view)))

(def ontological-types-ic
  "Every ontological type with its label, sorted by label, for the editor to
  search among in the browser."
  {:name  ::ontological-types
   :enter (fn [ctx]
            (assoc ctx
              :content
              {:ontological-types
               (->> (theo/q (:inference (editor-db)) op/ontological-types)
                    (map (fn [{:syms [?t ?label]}]
                           {:rdf/about ?t :rdfs/label ?label}))
                    (sort-by (comp str :rdfs/label))
                    (vec))}))})

(defn prefix-lemmas
  "The string `s` and the first few words that the `autocomplete` function
  of a view has for it, i.e. words that start with `s`."
  [autocomplete s]
  (->> (some-> (not-empty (shared/search-string s))
               (autocomplete))
       (map #(if (vector? %) (first %) %))
       (take 10)
       (cons s)
       (distinct)))

(defn- prefix-synsets
  "The synsets in the `view` of the words that start with the string `s`, as
  the search finds them: those of the word `s` itself first, then those of
  the first few words that the autocompletion has for `s`, 30 at most."
  [{:keys [db autocomplete] :as view} s]
  (when-let [synsets (some->> (prefix-lemmas autocomplete s)
                              (keep #(res/look-up-any-case (:inference @db)
                                                           %))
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
                                     (prefix-synsets (instance/editor-view)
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
                          (let [{:keys [db autocomplete]} (instance/editor-view)
                                {:keys [dn inference]} @db]
                            (->> (prefix-lemmas autocomplete lemma)
                                 (search/words dn inference)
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
                          (q/resource-labels (:inference (editor-db))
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
                  {:keys [dn inference]} (editor-db)
                  {:keys [orphans] :as removal}
                  (when id
                    (db.change/removal-parts dn id removal-rules))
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
                  {:keys [dn inference]} (editor-db)
                  counts (db.change/references dn ids removal-rules)]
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
  the browser. The page data says what they build on: the :release that the
  site holds, the :merged-files on top of it, each with its :name and its
  number of :changes, and the :merged-problem when the site couldn't load
  its merged file (see instance/merged-problem). The :repository is the
  address of the changes repository on GitHub, where the changes can become
  a pull request (see instance/changes-repository)."
  {:name  ::changes
   :enter (fn [{:keys [request] :as ctx}]
            (let [languages (resp/request->languages request)
                  {:keys [dataset merged]} (editor-db)]
              (assoc ctx
                :content {:languages      languages
                          :release        (bootstrap/release dataset)
                          :merged-files   (:files merged)
                          :merged-problem @instance/merged-problem
                          :repository     (instance/changes-repository)}
                :page-meta {:title (i18n/da-en languages "Ændringer" "Changes")
                            :page  :changes})))})

(def time-limit
  "The most milliseconds that the work on a change file may take, with the
  wait for the thread. The check of the largest removal takes about a
  minute."
  120000)

;; A check holds a copy of its changes in memory and validates on one
;; processor, and the host has two. So the work runs on one thread, and a few
;; calls can wait for it. A check stops at its deadline, which frees the
;; thread, so a wait is worth it, unlike in dk.cst.dannet.web.sparql.
(defonce executor
  (txn/executor 1 {:queue 4 :name "edit"}))

(def max-base-bytes
  "The most bytes that the :base of a check may hold. The check job sends
  every change that is merged since the release as the base, so it has room
  for several change files."
  (* 8 change/max-file-bytes))

(defn too-large?
  "Is the :changes or the :base of the change `file` over its size limit
  (see change/max-file-bytes and max-base-bytes)?

  Each is measured as the text of a change file (see change/file-text). The
  changes of a file then have the same size in the editor's check, which
  has no base, and in the check of its pull request, which has one."
  [{:keys [base changes] :as file}]
  (let [size #(alength (.getBytes ^String (change/file-text %) "UTF-8"))]
    (or (< change/max-file-bytes (size changes))
        (< max-base-bytes (size base)))))

(defn limited
  "The value of `f` called with the change file in the body of the Ring
  `request` and the time, in milliseconds, at which time-limit is up, on
  the thread of the executor.

  A file comes from anyone, so the work never throws. It returns a map of
  the :error for a body that isn't a change file and for a change that
  can't be made, with that :change. Work that isn't done is :refused as
  :too-large (see too-large?), :busy or, with a line in the log, :failed."
  [request f]
  (let [text     (endpoint/body-text request (+ change/max-file-bytes
                                                max-base-bytes))
        deadline (+ (System/currentTimeMillis) time-limit)
        failed   (fn [e]
                   (t/log! {:level :error :error e}
                           "The work on a change file failed")
                   {:refused :failed})]
    (if (= ::endpoint/too-large text)
      {:refused :too-large}
      (try
        (txn/with-hard-timeout executor time-limit
          (if-some [file (change/read-file text)]
            (if (too-large? file)
              {:refused :too-large}
              (f file deadline))
            {:error "Not a change file"}))
        (catch TimeoutException _
          {:refused :busy})
        (catch clojure.lang.ExceptionInfo e
          {:error  (ex-message e)
           :change (:change (ex-data e))})
        (catch Exception e
          (failed e))
        (catch StackOverflowError e
          (failed e))))))

(defn answered
  "The `ctx` with the `content` of an `answer`, and with the status of a
  refusal when the answer says that the work was :refused."
  [ctx {:keys [refused] :as answer} content]
  (cond-> (assoc ctx :content content)
    refused (assoc :response-status
                   ({:too-large 413 :busy 503 :failed 500} refused))))

(def retry-after-ic
  "Tell a client that was refused as busy when to ask again: after the
  longest that the work before its own can take."
  {:name  ::retry-after
   :leave (fn [ctx]
            (cond-> ctx
              (= 503 (get-in ctx [:response :status]))
              (assoc-in [:response :headers "Retry-After"]
                        (str (quot time-limit 1000)))))})

;; TODO: refuse a :base that is for another release than the site's. The
;; check job would send the name of the release that the merged file has.
(def check-ic
  "What the editorial shapes say about the changes in the body of the
  request, an EDN text as a change file has it (see
  shapes/validate-changes). The body can also be a map of the :changes and
  a :base of changes that are made first and aren't checked, e.g. the ones
  merged since the release. Without a :base, the merged changes of the site
  are the base, and the check is refused as busy until the site has them
  (see instance/awaiting-merged?).

  A change can break a rule of a resource that it doesn't name, e.g. one
  that refers to a removed resource. So the labels of the first hundred
  resources that the results are about come with them, as :entities. The
  work is limited, and a file that is refused has an :error (see limited)."
  {:name  ::check
   :enter (fn [{:keys [request] :as ctx}]
            (let [{:keys [dataset inference merged]} (editor-db)
                  check (limited
                          request
                          (fn [{:keys [base changes] :as file} deadline]
                            ;; An empty :base stays the base, so that a
                            ;; check can start from the release alone.
                            (if (and (nil? base) (instance/awaiting-merged?))
                              {:refused :busy}
                              (shapes/validate-changes
                                dataset
                                (or base (:changes merged))
                                changes
                                deadline))))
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

  The work is limited, and a file that is refused has an :error, as the
  check answers (see limited)."
  {:name  ::load
   :enter (fn [{:keys [request] :as ctx}]
            (let [{g :dn inference :inference} (editor-db)
                  answer (limited
                           request
                           (fn [file _]
                             (let [{:keys [changes nodes] :as work}
                                   (db.change/pending g (:changes file))]
                               {:work     work
                                ;; a change to a blank node doesn't name
                                ;; what holds it
                                :entities (q/resource-labels
                                            inference
                                            (into (change/resources changes)
                                                  (mapcat (juxt :subject
                                                                :property))
                                                  (vals nodes)))})))]
              (answered ctx answer answer)))})

(def check-route
  "The route of the check, which every site has, so that a change file can
  be checked before it is accepted."
  [prefix/check-path
   :post [retry-after-ic
          res/media-type-negotiation-ic
          check-ic
          res/response-body-ic]
   :route-name ::check])

(def routes
  "The routes of the editor that only a site with the editor has, by the
  paths that the browser asks for (see dk.cst.dannet.prefix)."
  #{[prefix/ontological-types-path
     :get [no-store-ic
           res/media-type-negotiation-ic
           ontological-types-ic
           res/response-body-ic]
     :route-name ::ontological-types]

    [prefix/synsets-path
     :get [no-store-ic
           res/media-type-negotiation-ic
           synsets-ic
           res/response-body-ic]
     :route-name ::synsets]

    [prefix/words-path
     :get [no-store-ic
           res/media-type-negotiation-ic
           words-ic
           res/response-body-ic]
     :route-name ::words]

    [prefix/entry-path
     :get [no-store-ic
           res/media-type-negotiation-ic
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
     :get [no-store-ic
           res/negotiation-ic
           changes-ic
           res/response-body-ic]
     :route-name ::changes]

    [prefix/load-path
     :post [retry-after-ic
            res/media-type-negotiation-ic
            load-ic
            res/response-body-ic]
     :route-name ::load]})
