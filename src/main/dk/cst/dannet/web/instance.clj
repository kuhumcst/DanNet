(ns dk.cst.dannet.web.instance
  "The live DanNet database and the structures derived from it.

  Everything here is a process-wide singleton realised lazily on first deref.
  Each derived structure is a defonce of what its ->name fn makes, so
  reset-derived! can swap in a fresh, unrealised one.

  A site with the editor has two views of its data: the release, which the
  vars here hold, and the release with the merged changes on top, which
  editors work from (see release-view and editor-view)."
  (:require [clojure.string :as str]
            [clojure.java.io :as io]
            [clojure.core.memoize :as memo]
            [cognitect.transit :as transit]
            [taoensso.telemere :as tel]
            [dk.cst.theophrastus :as theo]
            [dk.cst.dannet.shared :as shared]
            [dk.cst.dannet.prefix :as prefix]
            [dk.cst.dannet.release :as release]
            [dk.cst.dannet.similarity :as sim]
            [dk.cst.dannet.change.repository :as repository]
            [dk.cst.dannet.db.bootstrap :as bootstrap]
            [dk.cst.dannet.db.change :as db.change]
            [dk.cst.dannet.db.shapes :as shapes]
            [dk.cst.dannet.db.query :as q]
            [dk.cst.dannet.db.query.operation :as op]
            [dk.cst.dannet.db.search :as search]
            [dk.cst.dannet.web.section :as section]
            [dk.cst.dannet.web.sparql :as sparql]
            [dk.cst.dannet.web.hyponymy :as hyponymy])
  (:import [java.io File]
           [java.util Collections]
           [java.util.concurrent Executors ScheduledExecutorService
                                 ThreadFactory TimeUnit]))

(def dannet-opts
  "The options of the site, which are those of bootstrap/->dannet.

  Its :changes is the merged file of a changes repository, taken from the
  DANNET_CHANGES environment variable. It is either the path of the file or
  the address of the repository on GitHub. For an address, the site fetches
  the file from GitHub (see repository/read-merged). Without one, the site
  shows its release and has no editor, and a release is built without merged
  changes."
  (atom {:db-type     :tdb2
         :db-path     "db/tdb2"
         :input-dir   (release/version-dir release/from)
         :schema-uris prefix/schema-uris
         :changes     (not-empty (System/getenv "DANNET_CHANGES"))}))

(defn editor?
  "Whether the site has the editor, i.e. its :changes option names the
  merged file of a changes repository (see dannet-opts). An editor then
  works from the release with the merged changes on top."
  []
  (some? (:changes @dannet-opts)))

(defn changes-repository
  "The address of the changes repository on GitHub that the site fetches its
  merged file from, e.g. https://github.com/kuhumcst/DanNet-changes. Returns
  nil when the :changes option is the path of a file or isn't set (see
  dannet-opts)."
  []
  (let [address (:changes @dannet-opts)]
    (when (repository/merged-url address)
      address)))

;; TODO: the layer lacks the short label of a merged synset, and a merged
;; synset comes last in a search, since the ranks come from a file of the
;; release. The values that came from a merged change could also be marked,
;; with a link to its pull request.
(defn with-merged
  "The db map `dannet` with the changes of the `merged` map made on top in
  memory, with the schemas of `schema-uris` for inference (see
  db.change/layer and repository/places). Throws when the changes build on
  another release than the one in the database.

  Its :dn graph, its :base union and its :inference db have the changes, and
  its :merged is the map itself. Its :dataset stays the database, which
  holds the release."
  [{:keys [dataset] :as dannet} schema-uris {:keys [changes] :as merged}]
  (let [held (bootstrap/release dataset)]
    (when (not= held (:release merged))
      (throw (ex-info (str "The merged changes are for the release "
                           (:release merged) ", and the database holds "
                           (or held "no release that it names"))
                      {:merged (:release merged) :database held}))))
  (assoc (bootstrap/dataset->db
           (:db (db.change/layer dataset changes (repository/places merged)))
           schema-uris)
    :dataset dataset
    :merged merged))

;; build-db! is a named fn (not inlined in the delay) so reset-db! can swap in a
;; fresh delay to force a rebuild; a realised delay otherwise caches forever.
(defn build-db!
  "Realise the DanNet database from the current dannet-opts. With `refetch?`,
  wipe the stale/version-bound datasets and re-fetch the required versions
  first."
  [refetch?]
  (let [opts (assoc @dannet-opts :refetch? refetch?)]
    (sparql/reset-cache!)
    (tel/trace! {:id      :dannet.graph/build-db
                 :run-val :elided
                 :data    {:opts opts}}
                (let [dannet (bootstrap/->dannet opts)]
                  ;; Non-fatal SHACL check, run async to stay off the boot
                  ;; critical path; logs a summary via Telemere. Skipped without
                  ;; an input dir, i.e. under --no-bootstrap: the check walks the
                  ;; entire base graph, which on a memory-constrained host evicts
                  ;; the page cache the service needs to serve requests.
                  (when (:input-dir opts)
                    (future
                      (try
                        (shapes/validate-db dannet)
                        (catch Exception e
                          (tel/error! {:id :dannet.shapes/validate-error} e)))))
                  dannet))))

(defonce ^{:doc "Delay of the DanNet database, which holds the release: a map
of Theophrastus dbs, the :dataset, the :dn graph, the asserted :base union and
the :inference db. The merged changes are never in it (see merged-view)."}
  db
  (delay (build-db! false)))

(defn- ->superproperty-closure
  ([] (->superproperty-closure db))
  ([db] (delay (theo/superproperties (:inference @db)))))

(defonce superproperty-closure (->superproperty-closure))

(defn- cache-dir
  "Directory of the on-disk cache of derived structures, next to the database."
  []
  (io/file (.getParentFile (io/file (:db-path @dannet-opts))) "cache"))

(defn- cache-file
  "The on-disk cache file of the derived structure `nm`."
  [nm]
  (io/file (cache-dir) (str nm ".transit")))

(defn- read-cache
  "The derived structure data cached in `file`; nil when there is none or it
  can't be read."
  [^File file]
  (when (.exists file)
    (tel/trace! {:id      :dannet.graph/read-cache
                 :run-val :elided
                 :data    {:file (str file)}}
                (try
                  (with-open [in (io/input-stream file)]
                    (transit/read (transit/reader in :msgpack)))
                  (catch Exception e
                    (tel/error! {:id :dannet.graph/cache-read-error} e)
                    nil)))))

(defn- write-cache!
  "Cache the derived structure data `x` in `file` as transit msgpack."
  [^File file x]
  (io/make-parents file)
  (with-open [out (io/output-stream file)]
    (transit/write (transit/writer out :msgpack) x)))

(defn- clear-cache!
  "Delete the on-disk cache, e.g. when the database it derives from changes."
  []
  (run! io/delete-file (.listFiles (cache-dir))))

(defn- ->derived
  "Delay of the derived structure `nm` for the `db` delay: read from the
  on-disk cache when one exists, otherwise built with `build` and written to
  the cache. `attach` adds the uncached parts (memoised fns).

  With merged changes on top, the structure is built in memory. The cache
  belongs to the release, so it is neither read nor written then."
  [db nm build attach]
  (delay
    (attach (if (:merged @db)
              (build)
              (or (read-cache (cache-file nm))
                  (let [x (build)]
                    (write-cache! (cache-file nm) x)
                    x))))))

(defn- build-hypernym-graph
  "Build the cached part of `hypernym-graph` from the base graph `bg`."
  [bg]
  (tel/trace! {:id :dannet.graph/hypernym-graph :run-val :elided}
              (let [hg  (sim/build-hypernym-graph bg)
                    nd  (sim/node-depths hg)
                    pos (sim/synset->pos bg)]
                {:graph           hg
                 :node-depths     nd
                 :pos             pos
                 :taxonomy        (sim/taxonomy-depths nd pos)
                 ;; children with no real hypernym; see sim/build-hypernym-graph
                 :orthogonal-only (:orthogonal-only (meta hg))})))

(defn- attach-ancestor-distances
  "Add `:ad` to hypernym graph data `m`, memoised so scoring one synset against
  many reuses each distance map."
  [{:keys [graph] :as m}]
  (assoc m :ad (memo/lru (fn [s] (sim/ancestor-distances graph s))
                         :lru/threshold 10000)))

(defn- ->hypernym-graph
  ([] (->hypernym-graph db))
  ([db]
   (->derived db "hypernym-graph"
              #(build-hypernym-graph (:base @db))
              attach-ancestor-distances)))

(defonce hypernym-graph (->hypernym-graph))

;; Expose the similarity metrics as dnf:path / dnf:lch / dnf:wup SPARQL
;; functions. The graph is derefed lazily, on the first call. A function
;; isn't told which query it runs in, so the scores come from the release in
;; edit mode too.
(sim/register! (fn [] @hypernym-graph))

(defn- build-hyponym-graph
  "Build the cached part of `hyponym-graph` by inverting `hypernym-graph`."
  [hypernym-graph]
  (tel/trace! {:id :dannet.graph/hyponym-graph :run-val :elided}
              (let [{:keys [graph orthogonal-only]} hypernym-graph]
                {:graph           (sim/build-hyponym-graph graph)
                 :orthogonal-only orthogonal-only})))

(defn- attach-descendant-count
  "Add `:descendant-count` to hyponym or meronym graph data `m`, memoised so
  repeated branch-size look-ups during a subtree build (and across requests)
  don't re-walk the same descendants."
  [{:keys [graph] :as m}]
  (assoc m :descendant-count
         (memo/lru (fn [s] (hyponymy/hyponym-descendant-count graph s))
                   :lru/threshold 10000)))

(defn- ->hyponym-graph
  ([] (->hyponym-graph db hypernym-graph))
  ([db hypernym-graph]
   (->derived db "hyponym-graph"
              #(build-hyponym-graph @hypernym-graph)
              attach-descendant-count)))

(defonce hyponym-graph (->hyponym-graph))

(defn- build-meronym-graph
  "Build the cached part of `meronym-graph` from the base graph `bg`.

  Same shape as `hyponym-graph` so `hyponymy/hyponym-tree` can build meronym
  sunburst trees over it unchanged; no meronym is orthogonal-only."
  [bg]
  (tel/trace! {:id :dannet.graph/meronym-graph :run-val :elided}
              {:graph           (sim/build-meronym-graph bg)
               :orthogonal-only #{}}))

(defn- ->meronym-graph
  ([] (->meronym-graph db))
  ([db]
   (->derived db "meronym-graph"
              #(build-meronym-graph (:base @db))
              attach-descendant-count)))

(defonce meronym-graph (->meronym-graph))

(defn- add-word-entry
  "Register the DanNet written representation `w` as a search word in `m`."
  [m w]
  (update m (shared/search-string w) merge {:s w :word? true}))

(defn- add-form-entry
  "Register the COR `[lemma rep]` inflection pair in `m`. Inflections identical
  to their lemma and compound stems (e.g. \"plejehjems-\") are skipped."
  [m [lemma rep]]
  (let [k (shared/search-string rep)]
    (if (or (= k (shared/search-string lemma))
            (str/ends-with? rep "-"))
      m
      (-> m
          (update-in [k :s] #(or % rep))
          (update-in [k :lemmas] (fnil conj #{}) lemma)))))

(defn- sort-search-entries
  "Sort `entries` ({search-string entry}) into a vector of the search strings,
  `:ks`, and a parallel vector of their `:entries`."
  [entries]
  (let [ks (vec (sort (keys entries)))]
    {:ks      ks
     :entries (mapv entries ks)}))

(defn- build-search-index
  "Build `search-index`: the sorted search strings and their entries for every
  DanNet written representation and COR word form in the db map `dannet`."
  [{:keys [dataset dn] :as dannet}]
  (let [words   (->> (theo/q dn op/written-representations)
                     (into #{} (map '?writtenRep))
                     (map str))
        forms   (->> (theo/q (theo/named-graph dataset prefix/cor-graph)
                             op/cor-word-forms)
                     (map (juxt (comp str '?lemma) (comp str '?rep))))
        entries (reduce add-form-entry
                        (reduce add-word-entry {} words)
                        forms)]
    (tel/trace! {:id :dannet.graph/search-index :run-val :elided}
                (sort-search-entries entries))))

(defn- ->search-index
  ([] (->search-index db))
  ([db]
   (->derived db "search-index" #(build-search-index @db) identity)))

(defonce search-index (->search-index))

(defn- prefix-entries
  "The entries of `search-index` data `m` whose search strings start with `s`."
  [{:keys [ks entries] :as m} s]
  (let [i     (Collections/binarySearch ks s)
        start (if (neg? i) (- -1 i) i)
        end   (->> (subvec ks start)
                   (take-while #(str/starts-with? % s))
                   (count)
                   (+ start))]
    (subvec entries start end)))

(def derived
  "The structures cached on disk (see `->derived`) and their constructors, in
  build order: `hyponym-graph` derives from `hypernym-graph`."
  [[#'hypernym-graph ->hypernym-graph]
   [#'hyponym-graph ->hyponym-graph]
   [#'meronym-graph ->meronym-graph]
   [#'search-index ->search-index]])

(defn- completion-items
  "Convert a search index entry value `v` into autocompletion items: a string
  for a word match and `[lemma rep]` pairs for inflected form matches."
  [{:keys [s word? lemmas] :as v}]
  (cond-> (mapv (fn [lemma] [lemma s]) lemmas)
    word? (conj s)))

(defn- completion-sort-key
  "Sort key for autocompletion `item`: by the matched string, with word
  matches preceding inflected form matches."
  [item]
  (if (string? item)
    [(str/lower-case item) 0 item]
    [(str/lower-case (second item)) 1 (first item)]))

(defn- one-per-lemma
  "Keep one of the sorted autocompletion `items` per lemma: the word match if
  there is one, otherwise the first inflected form."
  [items]
  (let [seen (volatile! (into #{}
                              (comp (filter string?)
                                    (map shared/search-string))
                              items))]
    (into [] (filter (fn [item]
                       (or (string? item)
                           (let [lemma (shared/search-string (first item))]
                             (when-not (@seen lemma)
                               (vswap! seen conj lemma))))))
          items)))

(defn- ->autocomplete
  "A function that returns the auto-completions for a string from the
  search index that the function `index` returns (see autocomplete). The
  one of the release reads the var, so it follows a rebuilt index."
  ([] (->autocomplete #(deref search-index)))
  ([index]
   (memo/lu
     (fn [s]
       (->> (prefix-entries (index) s)
            (mapcat completion-items)
            (sort-by completion-sort-key)
            (one-per-lemma)
            (take 200)))                                    ; cap the payload
     :lu/threshold 2000)))

(defonce ^{:doc "Return auto-completions for `s` found in the graph, one per
lemma, capped at 200 items."}
  autocomplete
  (->autocomplete))

;; TODO: the relations overview page built from this only knows the wordnet
;;       relations and the external-link relations probed below; the newer
;;       dns: relations (e.g. the alternation links) are not explained
;;       anywhere on the site; consider including them here.
(defn- find-synset-relations
  "Find the synset relations in use in the graph `g`, including the relations
  used to link to other datasets (these are not typed as wn:SynsetRelType and
  therefore probed individually).

  Returns a map of `{rel entity}` where each entity is pruned to the label
  properties and rdfs:comment."
  [g]
  (let [in-use?    (fn [rel] (seq (theo/q g (op/relation-usage-query rel))))
        cross-rels (filter in-use? (second section/cross-link-section))
        rels       (map '?rel (theo/q g op/synset-relation-types))
        ks         (cons :rdfs/comment shared/label-keys-full)]
    (->> (concat rels cross-rels)
         (distinct)
         (map (fn [rel]
                [rel (select-keys (q/entity g rel) ks)]))
         (into {}))))

(defn- ->synset-rels
  ([] (->synset-rels db))
  ([db]
   (delay
     (tel/trace! {:id :dannet.graph/synset-relations :run-val :elided}
                 (find-synset-relations (:inference @db))))))

(defonce synset-rels (->synset-rels))

(defn- ->view
  "The view of the `db` delay: its :db, a delay of each structure that the
  site keeps from it, and its :autocomplete function.

  The delays only read `db` and each other, never the vars, so a view can be
  built before it replaces another."
  [db]
  (let [hypernym-graph (->hypernym-graph db)
        search-index   (->search-index db)]
    {:db                    db
     :hypernym-graph        hypernym-graph
     :hyponym-graph         (->hyponym-graph db hypernym-graph)
     :meronym-graph         (->meronym-graph db)
     :search-index          search-index
     :superproperty-closure (->superproperty-closure db)
     :synset-rels           (->synset-rels db)
     :autocomplete          (->autocomplete #(deref search-index))}))

(defn release-view
  "The view of the release, which readers see, in the form that ->view
  makes."
  []
  {:db                    db
   :hypernym-graph        hypernym-graph
   :hyponym-graph         hyponym-graph
   :meronym-graph         meronym-graph
   :search-index          search-index
   :superproperty-closure superproperty-closure
   :synset-rels           synset-rels
   :autocomplete          autocomplete})

(defonce ^{:doc "The view of the release with the merged changes on top (see
->view and with-merged), or nil while the site has none."}
  merged-view
  (atom nil))

(defn editor-view
  "The view that an editor works from: the release with the merged changes
  on top. It is the release itself on a site that has no merged changes to
  show (see release-view)."
  []
  (or @merged-view (release-view)))

(defn warm-entity-cache!
  "Pre-compute the expanded entities of the `n` synsets with most hyponyms
  in the `view`, 25 by default.

  Their entity look-ups are by far the slowest (multiple seconds when cold),
  so warming the LRU cache at boot and after a reload spares the first
  visitor of each page."
  ([view] (warm-entity-cache! view 25))
  ([{:keys [db hyponym-graph] :as view} n]
   (let [g (:inference @db)]
     (tel/trace! {:id      :dannet.graph/warm-entity-cache
                  :run-val :elided
                  :data    {:n n}}
                 (doseq [[synset _] (->> (:graph @hyponym-graph)
                                         (sort-by (comp count val) >)
                                         (take n))]
                   (q/expanded-entity g synset))))))

(defonce ^{:doc "A counter that is incremented every time the site's data has
been replaced. It identifies the data that something was generated from,
e.g. in the ETag of a response.

Increment it as the last step of a replacement. If old data or caches are
still in use, a response generated from them would get the new number."}
  generation
  (atom 0))

(defn- rebuild!
  "Build each of the `structures` again, pairs of a var and its constructor,
  and swap it in once it is built. Requests read the old one until then.
  The autocompletions that are remembered are dropped at the end."
  [structures]
  (try
    (doseq [[v build] structures]
      (alter-var-root v (constantly (doto (build) deref))))
    (memo/memo-clear! autocomplete)
    ;; Increment even when a build fails, since earlier structures are
    ;; already replaced.
    (finally
      (swap! generation inc))))

(defn warm-up!
  "Realise the derived structures from the on-disk cache, then rebuild each
  from the database, replacing the cached one and refreshing its cache."
  []
  (let [cached? (.exists (cache-dir))]
    (doseq [[v] derived]
      @@v)
    (when cached?
      (try
        ;; Clear first, or each fresh delay would read the stale cache back.
        (clear-cache!)
        (rebuild! derived)
        (catch Exception e
          (tel/error! {:id :dannet.graph/warm-up-error} e))))))

(defn reset-derived!
  "Replace every structure derived from the db with a freshly built one.

  Needed whenever the db underneath them is replaced; a realised delay would
  otherwise keep serving structures derived from the previous database."
  []
  (clear-cache!)
  (doseq [[v build] (into derived
                          [[#'superproperty-closure ->superproperty-closure]
                           [#'autocomplete ->autocomplete]
                           [#'synset-rels ->synset-rels]])]
    (alter-var-root v (constantly (build))))
  (swap! generation inc))

(defn forget-replaced!
  "Drop the pages, ancestries and labels that the site has cached from a view
  that it no longer shows.

  The key of a cache entry contains the graph that the entry was read from,
  so the entry keeps the data of its view in memory. Dropping the entries at
  a reload isn't enough. A request uses the same view from start to finish,
  so one that finishes after the reload adds an entry for the replaced view
  again. That's why watch-merged! also calls this at every check of the
  merged file."
  []
  ;; Do nothing for a site without a merged view: its `db` may not be built
  ;; yet, and a deref here would start the build.
  (when-some [merged @merged-view]
    (let [shown (mapcat vals [@db @(:db merged)])]
      (doseq [f    [q/expanded-entity q/hypernym-ancestry search/label-lookup]
              args (keys (memo/snapshot f))
              :when (not-any? #(identical? % (first args)) shown)]
        (memo/memo-clear! f args)))))

(defn reset-db!
  "Replace the db delay so the next deref rebuilds, with `refetch?` controlling
  whether stale datasets are wiped and re-fetched first. Lets restart-refetch
  force a rebuild even when the db is already built.

  The merged view is dropped, since it reads the db that is replaced. The
  next check of the merged file makes it again (see watch-merged!)."
  [refetch?]
  ;; not while a reload puts its view in place (see reload-merged!)
  (locking merged-view
    (alter-var-root #'db (constantly (delay (build-db! refetch?))))
    (reset! merged-view nil))
  (reset-derived!))

(defn reload-merged!
  "Make the merged view of the running site again with the changes of the
  `merged` map (see with-merged and editor-view). Throws when they can't be
  shown, or when reset-db! replaced the database meanwhile, and the site
  then stays as it is.

  The view of the release is left alone, and so is what the site has cached
  from it. Everything that the new view keeps from its data is built before
  it replaces the old one, so a failed reload changes nothing. Both are in
  memory meanwhile. The entity cache of the new view is warmed up at the
  end (see warm-entity-cache!)."
  [merged]
  (let [release db
        site    (with-merged @release (:schema-uris @dannet-opts) merged)
        view    (->view (doto (delay site) deref))
        _       (run! deref (filter delay? (vals view)))
        old     (locking merged-view
                  (when-not (identical? release db)
                    (throw (ex-info (str "The database was replaced while the"
                                         " merged changes were made")
                                    {})))
                  (first (reset-vals! merged-view view)))]
    (some-> old :db deref sparql/forget!)
    (forget-replaced!)
    (swap! generation inc)
    (tel/log! {:level :info
               :id    :dannet.graph/merged-reloaded
               :data  {:files (count (:files merged))
                       :count (count (:changes merged))}}
              "Showing the merged changes of the changed file in edit mode")
    ;; The reload itself has succeeded, so an error here must not fail it.
    (try
      (warm-entity-cache! view)
      (catch Exception e
        (tel/error! {:id :dannet.graph/warm-entity-cache-error} e)))))

(defn take-in-merged!
  "Read the merged `file` and make the merged view of the site with its
  changes, unless the view already has them (see reload-merged!). If that
  fails, the site is left unchanged and the next call tries again.

  Returns the reason for a failure, or nil. The next call takes it as
  `warned`, so that the same reason is only logged once."
  [file warned]
  (let [found (try
                (repository/read-merged file)
                (catch Exception e
                  {:unusable (ex-message e)}))
        why   (or (:unusable found)
                  (try
                    (when (not= found (some-> @merged-view :db deref :merged))
                      (reload-merged! found))
                    nil
                    (catch Exception e
                      (or (ex-message e) (.getName (class e))))))]
    (when (and why (not= why warned))
      (tel/log! {:level :warn
                 :id    :dannet.graph/merged-unusable
                 :data  {:file file :why why}}
                "The merged file couldn't be loaded, so the site is unchanged"))
    why))

(defonce ^{:doc "What checks the merged file of the site once a minute, or
nil when nothing does (see watch-merged!)."}
  merged-watch
  (atom nil))

(defonce ^{:doc "Why the site couldn't load its merged file at the last check,
or nil when it could (see take-in-merged!)."}
  merged-problem
  (atom nil))

(defn awaiting-merged?
  "Whether the site watches a merged file that it hasn't taken in yet, as
  in the first seconds after its start. The view of an editor is the
  release until then, without the merged changes that it is about to get."
  []
  (and (some? @merged-watch)
       (nil? @merged-view)
       (nil? @merged-problem)))

(defn unwatch-merged!
  "Stop checking the merged file of the site. A check that is running
  finishes first."
  []
  ;; Not shutdownNow, which interrupts a check that is running. An interrupt
  ;; can close a file that the thread is reading, e.g. one of the database.
  (some-> ^ScheduledExecutorService @merged-watch .close)
  (reset! merged-watch nil)
  (reset! merged-problem nil))

(defn watch-merged!
  "Check the merged file of the site now and then once a minute, and show
  its changes in edit mode when they change (see take-in-merged!). This
  replaces an earlier watch.

  The first check makes the merged view of a site that has just started.
  Every check also drops the cache entries of views that were replaced (see
  forget-replaced!). A site without a merged file isn't watched, and
  neither is one that produces a release, since that build writes the
  merged changes to the database."
  []
  (unwatch-merged!)
  (when-let [file (and release/between-releases? (:changes @dannet-opts))]
    (let [;; The executor stops running a task that throws. Each step has
          ;; its own catch, so a failing clean-up doesn't skip the file check.
          attempt (fn [step]
                    (try
                      (step)
                      (catch Throwable e
                        (tel/error! {:id :dannet.graph/merged-watch-error} e))))
          check   (fn []
                    (attempt forget-replaced!)
                    (attempt #(reset! merged-problem
                                      (take-in-merged! file @merged-problem))))
          factory (reify ThreadFactory
                    (newThread [_ runnable]
                      (doto (Thread. runnable "merged-watch")
                        (.setDaemon true))))]
      (reset! merged-watch
              (doto (Executors/newSingleThreadScheduledExecutor factory)
                (.scheduleWithFixedDelay check 0 60 TimeUnit/SECONDS))))))

(comment
  (autocomplete "sar")
  (autocomplete "spo")
  (autocomplete "tran")

  ;; Rebuild the derived structures without touching the database itself.
  (reset-derived!)

  ;; SHACL-validate the asserted graph against base shapes + baseline.
  ;; Logs a summary; :exceeded should be {} on a healthy system (~1 min).
  (shapes/validate-db @db)

  ;; Same, but keeping the result around for closer inspection.
  (def validation-result (shapes/validate-db @db))
  (shapes/by-shape (:results validation-result))
  (require '[dk.cst.theophrastus.shacl :as shacl])
  (shacl/by-severity validation-result)

  ;; SHACL-validate a single synset (cheap), e.g. against the editorial
  ;; shapes, the same call that will eventually gate writes.
  (shapes/validate-node (:base @db)
                        @shapes/editorial-shapes
                        :dn/synset-1522)

  ;; SHACL-validate a proposed edit (cheap): the changes are made on a copy of
  ;; the dn: graph in memory (nothing is written) and only touched subjects are
  ;; validated, against the editorial shapes by default.
  (shapes/validate-changes (:dataset @db)
                           [{:add #{[:dn/synset-1522 :skos/definition "..."]}}])

  ;; Full inferred-graph validation. EXPENSIVE: materializes inferences.
  (shapes/validate-inferred-db @db)
  #_.)
