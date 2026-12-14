(ns dk.cst.dannet.db.bootstrap
  "Build the DanNet database from the files of the release it is bootstrapped
  from (release/from); ->dannet is the entry point.

  The h/defn forms and the values listed in ->db-name are hashed into the
  database name, so changing their code or docstrings triggers a rebuild,
  while comments do not; a new build step must also be listed there. Inverse
  relations are not asserted but inferred by `reasoner`."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [clj-file-zip.core :as zip]
            [taoensso.telemere :as t]
            [dk.cst.theophrastus :as theo]
            [dk.cst.theophrastus.rules :as rules]
            [dk.cst.theophrastus.shacl :as shacl]
            [dk.cst.theophrastus.tdb2 :as tdb2]
            [dk.cst.theophrastus.txn :as txn]
            [dk.cst.dannet.change :as change]
            [dk.cst.dannet.change.repository :as repository]
            [dk.cst.dannet.db.query :as q]
            [dk.cst.dannet.db.query.operation :as op]
            [dk.cst.dannet.db :as db]
            [dk.cst.dannet.db.change :as db.change]
            [dk.cst.dannet.db.derived :as derived]
            [dk.cst.dannet.db.shapes :as shapes]
            [dk.cst.dannet.db.bootstrap.downloads :as downloads]
            [dk.cst.dannet.db.bootstrap.metadata :as md]
            [dk.cst.dannet.db.bootstrap.premon :as premon]
            [dk.cst.dannet.hash :as h]
            [dk.cst.dannet.release :as release]
            [dk.cst.dannet.shared :as shared]
            [dk.cst.dannet.prefix :as prefix])
  (:import [java.io File]
           [java.time LocalDateTime]
           [java.time.format DateTimeFormatter]))

(h/defn add-open-english-wordnet-labels!
  "Generate appropriate labels for the (otherwise unlabeled) OEWN in `dataset`."
  [dataset]
  (t/trace! {:id :dannet.bootstrap/oewn-labels :run-val :elided}
    (let [oewn-graph  (theo/named-graph dataset prefix/oewn-graph)
          label-graph (theo/named-graph dataset prefix/oewn-extension-graph)
          ms          (theo/q oewn-graph op/oewn-label-targets)
          collect-rep (fn [m {:syms [?synset ?rep]}]
                        (update m ?synset conj (str ?rep)))]
      (t/log! {:level :debug
               :id    :dannet.bootstrap/oewn-synset-labels
               :data  {:graph (str prefix/oewn-extension-uri)}}
              "Adding OEWN synset labels")
      (->> (reduce collect-rep {} ms)
           (map (fn [[synset labels]]
                  [synset :rdfs/label (md/en (shared/synset-label labels))]))
           (theo/transact! label-graph))
      (t/log! {:level :debug
               :id    :dannet.bootstrap/oewn-word-labels
               :data  {:graph (str prefix/oewn-extension-uri)}}
              "Adding OEWN sense and word labels")
      (->> ms
           (mapcat (fn [{:syms [?sense ?word ?rep]}]
                     [[?word :rdfs/label (md/en "\"" ?rep "\"")]
                      [?sense :rdfs/label ?rep]]))
           (theo/transact! label-graph))
      ;; Carry the CC BY 4.0 licence in the RDF itself, not just the export zip
      ;; (issue #96): the OEWN label extension is our derivative of the Open
      ;; English Wordnet, published under the same CC BY 4.0 licence.
      (t/log! {:level :debug
               :id    :dannet.bootstrap/oewn-license
               :data  {:graph (str prefix/oewn-extension-uri)}}
              "Adding OEWN extension licence metadata")
      (let [oewn-ext (prefix/uri->rdf-resource prefix/oewn-extension-uri)]
        (theo/transact!
          label-graph
          [[oewn-ext :dc/license "<https://creativecommons.org/licenses/by/4.0/>"]
           ["<https://creativecommons.org/licenses/by/4.0/>" :rdfs/label "CC BY 4.0"]
           [oewn-ext :dc/rights (md/en "DanNet-style labels for the Open English Wordnet; "
                                       "© the Open English Wordnet contributors, "
                                       "licensed under CC BY 4.0 (https://creativecommons.org/licenses/by/4.0/).")]])))))

;; TODO: move to separate ns
(h/defn add-open-english-wordnet!
  "Add the Open English WordNet to the `dataset`."
  [dataset]
  (t/trace! {:id :dannet.bootstrap/import-oewn :run-val :elided}
    (let [oewn-changefn (fn [temp]
                          (t/log! {:level :debug :id :dannet.bootstrap/oewn-clean}
                                  "Removing problematic OEWN entries")
                          (theo/retract! temp
                                         [(prefix/uri->rdf-resource prefix/oewn-uri)
                                          :lime/entry '_]))]
      (db/import-files dataset prefix/oewn-graph [downloads/oewn-ttl-path] oewn-changefn)
      (db/import-files dataset prefix/ili-graph [downloads/ili-path])))
  (add-open-english-wordnet-labels! dataset))

(h/defn add-framenet!
  "Add the framenet graph to `dataset`: the FrameNet 1.7 frame inventory
  converted from the PreMOn dump by the premon ns."
  [dataset]
  (t/trace! {:id :dannet.bootstrap/import-framenet :run-val :elided}
    (let [graph (theo/named-graph dataset prefix/framenet-graph)]
      (doseq [chunk (partition-all 500000 (premon/source-triples))]
        (db/safe-add! graph chunk))
      (txn/with-transaction (:model graph)
        (md/update-metadata! (get (md/metadata) 'frame) graph)))))

(h/defn add-in-scheme!
  "Add skos:inScheme to all DanNet, COR and COR.SEM resources (GitHub issue
  #175), mirroring how the OEWN marks scheme membership on its resources.
  Every URI subject residing in the resource namespace of its containing model
  is linked to the RDF resource of the relevant dataset. The COR.SEM IDs share
  the cor: namespace, so the sense inventory is set apart by its full COR.SEM.
  prefix; this also leaves the cor: words and frame: resources appearing as
  subjects in the cor-sem: graph unmarked, as they belong to other schemes
  (the frame: resources are marked in the framenet graph instead).
  The DDS dataset is deliberately left out since it contains no resources of
  its own, only annotations of dn: resources; the OEWN label extensions don't
  need it either."
  [dataset]
  (doseq [[graph ns-uri scheme] [[prefix/dn-graph prefix/dn-uri md/<dn>]
                                 [prefix/cor-graph prefix/cor-uri md/<cor>]
                                 [prefix/cor-sem-graph (str prefix/cor-uri "COR.SEM.") md/<cor-sem>]
                                 [prefix/framenet-graph prefix/framenet-uri md/<framenet>]]]
    (let [g      (theo/named-graph dataset graph)
          change (derived/in-scheme g ns-uri scheme)]
      (t/log! {:level :info
               :id    :dannet.bootstrap/add-in-scheme
               :data  {:scheme scheme
                       :count  (count (:add change))}}
              "Adding skos:inScheme to resources")
      (derived/write! g change))))

(h/defn regenerate-synset-labels!
  "Regenerate the rdfs:label of every dn: synset from the labels of its
  senses (see derived/synset-labels).

  Must run before regenerate-short-labels!, which reads the labels."
  [dataset]
  (let [g      (theo/named-graph dataset prefix/dn-graph)
        change (derived/synset-labels g)]
    (t/log! {:level :info
             :id    :dannet.bootstrap/regenerate-synset-labels
             :data  {:count (count (:add change))}}
            "Regenerating synset labels")
    (derived/write! g change)))

(h/defn regenerate-evoked-synsets!
  "Regenerate the ontolex:evokes links of every dn: word from its senses
  (see derived/evoked-synsets)."
  [dataset]
  (let [g      (theo/named-graph dataset prefix/dn-graph)
        change (derived/evoked-synsets g)]
    (t/log! {:level :info
             :id    :dannet.bootstrap/regenerate-evoked-synsets
             :data  {:added     (count (:add change))
                     :retracted (count (:retract change))}}
            "Regenerating the synsets that words evoke")
    (derived/write! g change)))

(h/defn regenerate-short-labels!
  "Regenerate every dns:shortLabel from its synset's rdfs:label, ranking the
  senses by COR.SEM centrality first and the shared/canonical entry-ID
  heuristic among equally central senses, breaking remaining ties by word
  polysemy (a proxy for word commonness). A short label is only emitted when
  canonical omits senses, with the \"…\" marker appended; otherwise
  rdfs:label suffices as-is.

  The centrality values reach the dn: senses through the sense matches of the
  cor-sem: graph, so this must run after that graph is imported."
  [dataset]
  (t/log! {:level :info
           :id    :dannet.bootstrap/regenerate-short-labels}
          "Regenerating short synset labels")
  (let [g          (theo/named-graph dataset prefix/dn-graph)
        sem-g      (theo/named-graph dataset prefix/cor-sem-graph)
        centrality (q/label-centralities
                     (theo/q sem-g op/centrality-query)
                     (theo/q sem-g op/eq-sense-match-query)
                     (theo/q g op/synset-sense-label-query))
        polysemy   (->> (theo/q g op/sense-label-polysemy)
                        (map (juxt (comp str '?senseLabel) '?polysemy))
                        (into {}))
        primary    (shared/centrality-primary centrality)
        tiebreak   (shared/polysemy-tiebreak polysemy)]
    (db/update-triples! dataset prefix/dn-graph op/synset-long-short-labels
      (fn [{:syms [?synset ?label]}]
        (when-let [short (shared/short-label primary tiebreak ?label)]
          [?synset :dns/shortLabel (md/da short)]))
      ;; Every existing short label is removed first, so none outlives a change
      ;; that makes rdfs:label suffice.
      (fn [{:syms [?synset ?shortLabel]}]
        (when ?shortLabel
          [?synset :dns/shortLabel ?shortLabel])))))

(defn release-changes
  "The merged changes that the build of a release makes, read from `file`,
  the merged file of a changes repository (see repository/merged). Returns
  nil between releases and when there is no `file`.

  Throws when `file` isn't there or isn't a merged file, and when its
  changes build on another release than the one that the build starts
  from."
  [file]
  (when (and file (not release/between-releases?))
    (let [{:keys [changes] :as merged} (repository/read-merged file)]
      (when (not= release/from (:release merged))
        (throw (ex-info (str file " is for the release " (:release merged)
                             ", and the build starts from " release/from)
                        {:file file :release (:release merged)})))
      changes)))

(h/defn apply-changes!
  "Make the `changes` in the dn: graph of `dataset`, in order and in one
  write transaction.

  The changes are validated first (see shapes/validate-changes), so a stale
  change or one that breaks an editorial rule stops the build, and so does
  a temporary ID, which must never be released. Must run after
  add-open-english-wordnet!, since the rules look up the targets of English
  links."
  [dataset changes]
  (when-some [ids (not-empty (change/temporary-ids changes))]
    (throw (ex-info "The changes of the release have temporary IDs"
                    {:ids ids})))
  (t/log! {:level :info
           :id    :dannet.bootstrap/apply-changes
           :data  {:count (count changes)}}
          "Applying the changes of the release")
  (let [results    (shacl/by-severity (shapes/validate-changes dataset changes))
        violations (:sh/Violation results)
        warnings   (:sh/Warning results)
        g          (theo/named-graph dataset prefix/dn-graph)]
    (when warnings
      (t/log! {:level :warn
               :id    :dannet.bootstrap/change-warnings
               :data  {:by-shape (shapes/by-shape warnings)}}
              "The changes of the release give SHACL warnings"))
    (when violations
      (throw (ex-info "The changes of the release break the editorial rules"
                      {:violations violations})))
    (txn/with-write-transaction g
      (run! #(db.change/apply-change! g %) changes))))

(h/defn retype-long-literals!
  "Rewrite the xsd:long literals in the graphs of `dataset` as xsd:integer
  literals of the same value.

  Aristotle wrote a Clojure long as an xsd:long, while Theophrastus writes it
  as an xsd:integer, like a bare number in SPARQL and Turtle. The earlier
  releases hold xsd:long values in the cor-sem: and dds: graphs, which a query
  matching an xsd:integer by term would miss."
  [dataset]
  (t/log! {:level :info
           :id    :dannet.bootstrap/retype-long-literals}
          "Rewriting the xsd:long literals as xsd:integer")
  (let [longs    "SELECT (COUNT(*) AS ?n)
                  WHERE {
                    GRAPH ?g { ?s ?p ?o FILTER(datatype(?o) = xsd:long) }
                  }"
        found    (get (first (theo/q dataset longs)) '?n)
        expected 24549]
    (assert (= expected found)
            (str "expected " expected " xsd:long literals, found " found))
    (theo/update! dataset
                  "DELETE { GRAPH ?g { ?s ?p ?o } }
                   INSERT { GRAPH ?g { ?s ?p ?integer } }
                   WHERE {
                     GRAPH ?g { ?s ?p ?o FILTER(datatype(?o) = xsd:long) }
                     BIND(xsd:integer(?o) AS ?integer)
                   }")))

(h/defn make-release-changes!
  "Apply the changes that produce this release to `dataset`, i.e. deletions
  and additions to either of the export datasets. The merged `changes` are
  among them (see release-changes).

  Nothing runs while `to` equals `from`: the database then reproduces the
  release it was bootstrapped from and must stay faithful to it. Setting `to`
  cuts a release and enables the changes below, which are cleared out once that
  release has shipped."
  [dataset changes]
  (when-not release/between-releases?
    (t/log! {:level :info
             :id    :dannet.bootstrap/release-changes
             :data  {:from release/from :to release/to}}
            "Applying release changes")

    ;; ==== Changes for this particular release. ====
    (when-not changes
      (t/log! {:level :warn
               :id    :dannet.bootstrap/no-merged-changes}
              "No changes file is set, so the release gets no merged changes"))
    (apply-changes! dataset changes)
    (retype-long-literals! dataset)

    ;; ==== Derived data, regenerated for every release. NOT cleared out. ====
    (add-in-scheme! dataset)
    (regenerate-synset-labels! dataset)
    (regenerate-short-labels! dataset)
    (regenerate-evoked-synsets! dataset)))

(defn ->dataset
  "The db of a dataset of the given `db-type`, :tdb2 or :in-mem, with the
  DanNet prefixes. TDB2 also requires a `db-path`.

  NOTE: TDB2 *always* requires transactions when reading from or writing to
  the database."
  [db-type & [db-path]]
  (case db-type
    :tdb2 (tdb2/connect db-path {:prefixes prefix/prefixes})
    :in-mem (theo/db {:prefixes prefix/prefixes})))

(defn- log-entry
  [db-name db-type input-dir]
  (let [now       (LocalDateTime/now)
        formatter (DateTimeFormatter/ofPattern "yyyy/MM/dd HH:mm:ss")
        filenames (sort (->> (file-seq input-dir)
                             (remove #{input-dir})
                             (map #(.getName ^File %))))]
    (str
      "Location: " db-name "\n"
      "Type: " db-type "\n"
      "Created: " (.format now formatter) "\n"
      "Input data: " (str/join ", " filenames))))

(defn logged-db-name
  "The db-name of the last build recorded in the log at `log-path`, which a
  start without an input dir reopens."
  [log-path]
  (->> (slurp log-path)
       (re-seq #"Location: (.+)")
       (last)
       (second)))

(def reasoner
  "The custom reasoner inferring many triples present in the complete dataset.

  The rules in 'dannet.rules' are purpose-built for DanNet, covering only
  owl:inverseOf and rdfs:subPropertyOf entailment as tabled backward rules."
  (rules/reasoner (rules/parse (io/resource "etc/dannet.rules"))
                  {:mode                        :hybrid
                   :transitive-closure-caching? true}))

(defn release
  "The release that the `dataset` db holds, i.e. the version that its dn:
  graph states for the dataset, or nil when it states none."
  [dataset]
  (->> (theo/triples (theo/named-graph dataset prefix/dn-graph)
                     [md/<dn> :owl/versionInfo '_])
       first
       last))

(defn dataset->db
  "The DanNet db map of the `dataset` db: the :dataset itself, its :dn graph,
  the :base union of its named graphs, and the :inference db, which infers
  with the schemas of `schema-uris` when they are provided and is the :base
  db otherwise.

  The SPARQL endpoint queries the :base db, since inference is opt-in there."
  [dataset & [schema-uris]]
  (let [base (theo/union-graph dataset)]
    {:dataset   dataset
     :dn        (theo/named-graph dataset prefix/dn-graph)
     :base      base
     :inference (if schema-uris
                  (let [schema (db/->schema-model schema-uris)]
                    ;; A plain :info log, not a trace! around createInfModel:
                    ;; Jena builds the InfModel lazily, so tracing here would
                    ;; report a near-zero runtime. The real inference cost is
                    ;; realized later, on first traversal; see the
                    ;; :dannet.graph/* traces in dk.cst.dannet.web.instance.
                    (t/log! {:level :info
                             :id    :dannet.graph/inference-model
                             :data  {:schema-count (count schema-uris)}}
                            "Constructing inference model")
                    (theo/db (rules/inf-model reasoner schema (:model base))
                             {:prefixes (:prefixes dataset)}))
                  base)}))

(defn prepare-input-dir!
  "Check that `input-dir` holds the datasets of release/from, or refetch them
  when `refetch?`, then reload the indegree cache they include."
  [input-dir refetch?]
  (downloads/assert-input-dir! input-dir release/from)
  (if refetch?
    (downloads/refetch-datasets! input-dir release/from)
    (downloads/assert-datasets-present! input-dir))
  ;; The indegree cache can arrive with the fetch above, i.e. after this
  ;; namespace was loaded, so the delay is re-derived here.
  (q/reload-synset-indegrees!))

(defn assert-expected-dannet-release!
  "Assert that the DanNet data in `graph` is the expected release to bootstrap
  from.

  On mismatch, reports the version actually found so it's diagnosable: the
  dataset-level <dn> owl:versionInfo is authoritative, but older releases carry
  no such triple, so we fall back to a sample of any versionInfo values present."
  [graph]
  (let [expected (theo/triples graph [md/<dn> :owl/versionInfo release/from])]
    (when (empty? expected)
      (let [dn-vers (->> (theo/triples graph [md/<dn> :owl/versionInfo '_])
                         (map (comp str last))
                         (distinct)
                         (vec))
            actual  (if (seq dn-vers)
                      dn-vers
                      (->> (theo/triples graph ['_ :owl/versionInfo '_])
                           (map (comp str last))
                           (distinct)
                           (take 5)
                           (vec)))]
        (t/log! {:level :error
                 :id    :dannet.bootstrap/unexpected-release
                 :data  {:expected release/from
                         :actual   actual}}
                "Bootstrap files are not the expected release")
        (throw (ex-info (str "bootstrap files not the expected release. Expected "
                             (pr-str release/from) ", found "
                             (if (seq actual) (pr-str actual) "no owl:versionInfo")
                             ". Restart with refetch (--refetch, or restart-refetch "
                             "in the REPL) to download the expected release.")
                        {:expected release/from
                         :actual   actual}))))))

(h/defn import-release-zips!
  "Import the release zips in `input-dir` into their graphs in `dataset`,
  replacing the dataset metadata of each with what `metadata` holds for its
  prefix.

  The DanNet graph is checked by assert-expected-dannet-release! before it is
  added to `dataset`."
  [dataset input-dir metadata]
  (let [zip-file? (comp #(str/ends-with? % ".zip") #(.getName %))
        ttl-file? (comp #(str/ends-with? % ".ttl") #(.getName %))]
    (doseq [zip-file (filter zip-file? (file-seq input-dir))]
      ;; A .ttl left behind by a failed import would be mistaken for this
      ;; zip's own, so any stray one is deleted first.
      (run! zip/delete-file (filter ttl-file? (file-seq input-dir)))
      ;; unzip writes to (str output-parent (.getName entry)) with no
      ;; separator, so output-parent must be a dir path ending in "/";
      ;; otherwise entries get the zip's own path prepended (e.g.
      ;; "oewn-extension.zipoewn-extension.ttl").
      (zip/unzip zip-file (str (.getParent ^File zip-file) "/"))
      ;; Each zip holds one .ttl (beside LICENSE and README.txt) that is deleted
      ;; after import, so the only .ttl in input-dir is the one just unzipped.
      (let [ttl-file  (first (filter ttl-file? (file-seq input-dir)))
            model-uri (prefix/zip-file->uri (.getName zip-file))
            prefix    (prefix/uri->prefix model-uri)
            update!   (when prefix
                        (partial md/update-metadata! (metadata prefix)))
            ;; Special behaviour to check bootstrap files version
            changefn  (if (= prefix 'dn)
                        (fn [temp]
                          (t/log! {:level :debug
                                   :id    :dannet.bootstrap/version-check
                                   :data  {:model (str model-uri)}}
                                  "Checking bootstrap version")
                          (assert-expected-dannet-release! temp)
                          (update! temp))
                        update!)]
        (db/import-files dataset (prefix/uri->rdf-resource model-uri) [ttl-file]
                         changefn)
        (zip/delete-file ttl-file)))))

(declare ->dannet)

(defn- form-hash
  "The hash of the form of the h/defn var `v`. Throws when it has none, since
  a change to its code would then leave the name of the database as it was."
  [v]
  (or (:hash (meta v))
      (throw (ex-info (str v " has no hash; define it with h/defn")
                      {:var v}))))

(defn ->db-name
  "The name of the database that is built from the release `files` and the
  merged `changes` (see release-changes): a hash of the files, and a hash
  of the changes with the code and the values that the build uses.

  The code that only a release needs counts for the build of a release
  alone (see release/between-releases?). Any other database is named after
  the release that it holds, so a merge renames nothing."
  [files changes]
  (let [code         [#'import-release-zips!
                      #'add-open-english-wordnet!
                      #'add-open-english-wordnet-labels!
                      #'add-framenet!
                      #'premon/premon-index
                      #'premon/source-triples
                      #'md/add-dataset-statistics!
                      #'md/metadata
                      #'md/update-metadata!
                      #'->dannet]
        ;; The hashes of the code don't cover the values that it reads, so a
        ;; version bump also renames the db.
        values       [premon/fe-status
                      premon/frame-relations
                      premon/fe-relations
                      prefix/schemas
                      release/to
                      release/oewn-version
                      release/premon-version
                      release/cor-version
                      release/cor-ext-version
                      release/cor-sem-version]
        release-code (when-not release/between-releases?
                       [#'make-release-changes!
                        #'apply-changes!
                        #'retype-long-literals!
                        #'add-in-scheme!
                        #'regenerate-synset-labels!
                        #'regenerate-short-labels!
                        #'regenerate-evoked-synsets!
                        #'derived/in-scheme
                        #'derived/synset-labels
                        #'derived/evoked-synsets
                        #'derived/write!])]
    (str (h/pos-hash files)
         "-"
         (h/pos-hash [(mapv form-hash (concat code release-code))
                      values
                      changes]))))

(h/defn ->dannet
  "Create the DanNet db map from the release files in `input-dir`, reusing a
  completed build with the same db-name.

    :input-dir   - the release/from bootstrap dir as a File; when absent, the
                   database of the last build in the log is reopened
    :db-type     - :tdb2 or :in-mem; defaults to :in-mem
    :db-path     - where to persist the TDB2 data and the build log
    :schema-uris - the schemas behind the inference model
    :changes     - the merged file of a changes repository, whose changes
                   the build of a release makes (see release-changes)
    :refetch?    - first wipe and re-download the release files in input-dir"
  [& {:keys [^File input-dir db-path db-type schema-uris changes refetch?]
      :or   {db-type :in-mem} :as opts}]
  (let [log-path (str db-path "/log.txt")]
    (if input-dir
      ;; Prepared first, since the file-seq below expects the inputs on disk.
      (let [_              (prepare-input-dir! input-dir refetch?)
            files          (->> (file-seq input-dir)
                                (filter #(re-find #"\.zip$" (.getName ^File %))))
            merged         (release-changes changes)
            db-name        (->db-name files merged)
            full-db-path   (str db-path "/" db-name)
            ;; Written as the final build step below; a directory without it
            ;; is a partial build (e.g. an exception mid-build) and is rebuilt.
            build-complete (io/file full-db-path "build-complete.txt")
            db-exists?     (.exists build-complete)
            new-entry      (log-entry db-name db-type input-dir)
            dataset        (->dataset db-type full-db-path)
            ;; Include the current build hash to make debugging easier
            metadata'      (update (md/metadata) 'dn conj [md/<dn> :dns/build db-name])]
        (t/log! {:level :debug
                 :id    :dannet.bootstrap/db-path
                 :data  {:path full-db-path}}
                "Resolved database path")
        (if db-exists?
          (do
            (t/event! :dannet.bootstrap/build-skipped
                      {:level :info
                       :msg   "Skipping build (database already exists)"
                       :data  {:db-name db-name}})
            (dataset->db dataset schema-uris))
          (t/trace! {:id      :dannet.bootstrap/build
                     :run-val :elided
                     :data    {:db-name db-name
                               :db-type db-type
                               :input   (.getName input-dir)
                               :path    full-db-path}}
            (do
              (t/log! {:level :info
                       :id    :dannet.bootstrap/build-started
                       :data  {:db-name db-name :input (.getName input-dir)}}
                      "Building new database")
              (import-release-zips! dataset input-dir metadata')

              ;; The English is always explicitly added as it is not part of our
              ;; own latest export (only the DanNet-like labels we produce are).
              ;; It is imported BEFORE the release changes, some of which may
              ;; need the OEWN graph for lookups.
              (add-open-english-wordnet! dataset)

              ;; The FrameNet frame inventory likewise arrives by download rather
              ;; than as part of our own export; add-in-scheme! in the release
              ;; changes marks it.
              (add-framenet! dataset)

              (make-release-changes! dataset merged)

              ;; Runs after the release changes so that the dataset
              ;; statistics reflect the data actually being exported.
              (md/add-dataset-statistics! dataset)

              (t/log! {:level :info
                       :id    :dannet.bootstrap/db-created
                       :data  {:db-name db-name}}
                      "Database created")
              (spit log-path (str new-entry "\n----\n") :append true)
              ;; An :in-mem db never creates the directory.
              (when (.isDirectory (io/file full-db-path))
                (spit build-complete new-entry))
              (dataset->db dataset schema-uris)))))
      (let [db-name      (logged-db-name log-path)
            full-db-path (str db-path "/" db-name)
            dataset      (->dataset db-type full-db-path)]
        (t/log! {:level :warn :id :dannet.bootstrap/no-input-dir}
                "No input dir provided; reusing existing database from log")
        (dataset->db dataset schema-uris)))))
