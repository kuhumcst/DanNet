(ns dk.cst.dannet.db.shapes
  "SHACL validation of the DanNet graph.

  Bundles structural shapes (resources/schemas/internal/shapes/) with helpers
  to validate a graph, a single focus node, or a proposed set of changes, and
  return violations as Clojure data. The shapes are split by target:

    * base.ttl      - invariants of the asserted (base) graph
    * inferred.ttl  - relation completeness; INFERRED model only
    * editorial.ttl - stricter rules for edited data, which the editor
                      also reads its fields from (property-constraints)

  Current uses:
    * clojure.test assertions over small fixtures (see test ns),
    * a non-fatal bootstrap/CI check that logs anomalies via Telemere,
      comparing violation counts to a known baseline (shapes-baseline.edn), and
    * a release gate aborting RDF exports on baseline regressions
      (`validate-export!`, called from dk.cst.dannet.db.export.rdf), and
    * the check of proposed changes against the editorial shapes
      (`validate-changes`)."
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [dk.cst.theophrastus :as theo]
            [dk.cst.theophrastus.convert :as convert]
            [dk.cst.theophrastus.shacl :as shacl]
            [dk.cst.theophrastus.txn :as txn]
            [dk.cst.dannet.db :as db]
            [dk.cst.dannet.db.change :as db.change]
            [dk.cst.dannet.db.derived :as derived]
            [dk.cst.dannet.prefix :as prefix]
            [taoensso.telemere :as t])
  (:import [java.util.concurrent TimeoutException]
           [org.apache.jena.query Dataset]
           [org.apache.jena.rdf.model Model ModelFactory Property RDFList
                                      RDFNode Resource Statement]
           [org.apache.jena.shacl Shapes]
           [org.apache.jena.graph Graph Node NodeFactory Triple]
           [org.apache.jena.graph.compose Delta]
           [org.apache.jena.riot RDFDataMgr]
           [org.apache.jena.sparql.core DatasetGraph DatasetGraphFactory]))

;; TODO: shapes are kept internal for now, but since SHACL shapes are plain
;; RDF, consider eventually publishing them as Linked Open Data under the dns:
;; namespace (alongside dannet-schema.ttl, cf. prefix.cljc) once they have
;; stabilised.
(def shapes-resources
  "SHACL shape files by target; :inferred and :editorial extend :base."
  {:base      "schemas/internal/shapes/base.ttl"
   :inferred  "schemas/internal/shapes/inferred.ttl"
   :editorial "schemas/internal/shapes/editorial.ttl"})

(defn load-shapes
  "Parse the SHACL shapes at one or more classpath `resources` into a single
  Jena `Shapes`, merging the shape graphs."
  [resource & resources]
  (shacl/parse (map io/resource (cons resource resources))))

(def shapes
  "The default shapes for the asserted (base) graph, parsed once."
  (delay (load-shapes (:base shapes-resources))))

;; NOTE: all shapes use SPARQL-based targets scoped to the dn: namespace --
;; DanNet only validates the dataset it controls, so companion datasets (COR,
;; OEWN) are deliberately not targeted. See the SCOPE note in base.ttl.
(def inferred-shapes
  "Base + relation-completeness shapes; only valid against the INFERRED model."
  (delay (load-shapes (:base shapes-resources)
                      (:inferred shapes-resources))))

(def editorial-shapes
  "Base + stricter editorial shapes; meant for gating newly edited data via
  targeted `validate-node` calls, never for validating the full graph."
  (delay (load-shapes (:base shapes-resources)
                      (:editorial shapes-resources))))

(defn sh
  "The property of the SHACL vocabulary with the `local-name` in `model`."
  ^Property [^Model model local-name]
  (.createProperty model (str "http://www.w3.org/ns/shacl#" local-name)))

(defn data
  "The Clojure value of the RDF node `x`, with DanNet's keywords for IRIs."
  [^RDFNode x]
  (convert/data (.asNode x) prefix/prefixes))

(defn objects
  "The resources that the resource `r` has as the objects of the SHACL
  property with the `local-name`."
  [^Resource r local-name]
  (map #(.getResource ^Statement %)
       (iterator-seq (.listProperties r (sh (.getModel r) local-name)))))

(defn- shape-constraints
  "The constraints of the `shape` that a field can use, as a map: the :min
  and :max count, the :languages of a text, the values to choose :in, the
  :class and :datatype of a value, :iri? when a value has to be an IRI, and
  the :pattern of a value with its :description in each language."
  [^Resource shape]
  (let [model   (.getModel shape)
        values  (fn [local-name]
                  (map #(.getObject ^Statement %)
                       (iterator-seq
                         (.listProperties shape (sh model local-name)))))
        members (fn [^RDFNode x]
                  (mapv data (.asJavaList ^RDFList (.as x RDFList))))]
    (into {}
          (keep (fn [[k local-name]]
                  (when-some [[^RDFNode x :as xs] (seq (values local-name))]
                    (when-some [v (case k
                                    (:languages :in) (members x)
                                    :description (set (map data xs))
                                    :iri? (when (= "IRI" (.getLocalName
                                                           (.asResource x)))
                                            true)
                                    (data x))]
                      [k v]))))
          {:min         "minCount"
           :max         "maxCount"
           :languages   "languageIn"
           :in          "in"
           :class       "class"
           :datatype    "datatype"
           :iri?        "nodeKind"
           :pattern     "pattern"
           :description "description"})))

(defn- warns?
  "Does the `shape` only warn, and not block a write?"
  [^Resource shape]
  (= "Warning" (some-> (first (objects shape "severity"))
                       (.getLocalName))))

(defn- property-shapes
  "The property shapes of the node `shape`, and of the node shapes that it
  names with sh:node."
  [^Resource shape]
  (concat (objects shape "property")
          (mapcat property-shapes (objects shape "node"))))

(defn merge-constraints
  "The maps `ms` of a property to its constraints as one map, where a
  property has the constraints of them all."
  [& ms]
  (apply merge-with (partial merge-with merge) ms))

(defn- node-constraints
  "The constraints that the node `shape` puts on the properties of a node,
  as a map of a property to its constraints (see shape-constraints): those
  that block a write under :must, and those that only warn under :should.

  A property shape can name the shape of its values with sh:node. What that
  shape says of a value itself counts for the property, as a relation has it
  for a synset. What it says of the properties of a value is under :node, as
  a word has it for its form."
  [^Resource shape]
  (reduce (fn [acc [k property-shape]]
            (let [value-shapes (objects property-shape "node")
                  constraints  (apply merge
                                      (shape-constraints property-shape)
                                      (map shape-constraints value-shapes))
                  node         (->> (map node-constraints value-shapes)
                                    (apply merge-constraints))]
              (cond-> acc
                (seq constraints)
                (update-in [k (if (warns? property-shape) :should :must)]
                           merge constraints)

                (seq node)
                (update-in [k :node] merge-constraints node))))
          {}
          (for [property-shape (property-shapes shape)
                path           (objects property-shape "path")
                :when          (.isURIResource ^Resource path)]
            [(data path) property-shape])))

(defn property-constraints
  "The constraints that `shapes` put on the properties of each class that
  they target, as a map of a class to the constraints of its node shapes
  (see node-constraints).

  Only a node shape with a class as its target is read, along with the node
  shapes that it names with sh:node, and only a property shape with a
  property as its path. A sequence path or a SPARQL constraint is about more
  than one value, which a field can't use."
  [^Shapes shapes]
  (let [model (ModelFactory/createModelForGraph (.getGraph shapes))]
    (reduce (fn [acc [class shape]]
              (update acc (data class) merge-constraints
                      (node-constraints shape)))
            {}
            (for [shape (iterator-seq (.listSubjectsWithProperty
                                        model (sh model "targetClass")))
                  class (objects shape "targetClass")]
              [class shape]))))

(def editorial-constraints
  "The constraints of the editorial shapes, as property-constraints has them."
  (delay (property-constraints @editorial-shapes)))

(defn constraints-of
  "The constraints on the properties of a resource with the `types`, merged
  from those of each of its classes in `constraints`."
  [constraints types]
  (apply merge-constraints (keep constraints types)))

;; The report results have DanNet keywords for IRIs, so they can be diffed
;; against the EDN baseline. :source-shape is the stable identity used for
;; baselines and grouping; the reason every property shape in the TTL has an
;; explicit IRI instead of the usual blank node. :sh/Violation blocks a write (see
;; shacl/violations?); :sh/Warning only surfaces in the UI.
(defn validate
  "Validate `db` against `shapes` (a Jena `Shapes`) in a read transaction,
  returning

    {:conforms? boolean, :results [{:focus-node ...} ...]}.

  A result is a map from dk.cst.theophrastus.shacl:

  - :focus-node, the resource that breaks a rule;
  - :path, the property that the rule is about as a keyword, a longer path
    as a string, or nil when the rule is about the resource as a whole;
  - :value, the value that breaks the rule, or nil when it is one that the
    resource lacks;
  - :source-shape and :constraint-component, the shape and its kind of rule;
  - :severity, :sh/Violation or :sh/Warning;
  - :message, the messages of the shape as a set, one for each language."
  ([db]
   (validate db @shapes))
  ([db ^Shapes shapes]
   (shacl/validate db shapes)))

(defn validate-node
  "Validate a single focus `node` of `db` against `shapes` in a read
  transaction. Only shapes targeting the node are checked, making this cheap
  enough to gate individual writes (e.g. a change).

  The `node` may be a Jena Node, a prefixed keyword (e.g. :dn/synset-999), or
  an IRI in angle brackets. Returns the same result map as `validate`."
  ([db node]
   (validate-node db @shapes node))
  ([db ^Shapes shapes node]
   (shacl/validate db shapes node)))

(defn- owners
  "The named resources in the Graph `g` that reach the blank node `n`
  through blank nodes, e.g. the word of a written form."
  [^Graph g ^Node n]
  (loop [todo  [n]
         seen  #{n}
         found #{}]
    (if-let [x (peek todo)]
      (let [new (into []
                      (comp (map #(.getSubject ^Triple %))
                            (distinct)
                            (remove seen))
                      (.toList (.find g Node/ANY Node/ANY ^Node x)))]
        (recur (into (pop todo) (filter #(.isBlank ^Node %)) new)
               (into seen new)
               (into found (remove #(.isBlank ^Node %)) new)))
      found)))

(defn- with-graph
  "A DatasetGraph of the named graphs of `dsg`, with the Graph `g` as the
  one named `n`."
  ^DatasetGraph [^DatasetGraph dsg ^Node n ^Graph g]
  (let [general (DatasetGraphFactory/createGeneral)]
    (doseq [^Node m (iterator-seq (.listGraphNodes dsg))]
      (.addGraph general m (.getGraph dsg m)))
    (doto general (.addGraph n g))))

(defn- graph-db
  "A db of the Jena Graph `g` with `prefixes`, without writing them to it."
  [^Graph g prefixes]
  (theo/->Db (ModelFactory/createModelForGraph g) nil prefixes nil))

(defn- link-result?
  "Does the `result` only say that a resource doesn't conform to the node
  shape that its own node shape names with sh:node?

  The named shape reports each of its problems for the resource itself, with
  the severity of each. This result would repeat them as one violation, also
  when they only warn."
  [{:keys [constraint-component path] :as result}]
  (and (= constraint-component :sh/NodeConstraintComponent)
       (nil? path)))

(defn- linked-properties
  "The properties that a rule of `shapes` reads backwards, from a value to
  what points to it, as a set of Jena Nodes: the values of sh:inversePath."
  [^Shapes shapes]
  (let [inverse-path (NodeFactory/createURI
                       "http://www.w3.org/ns/shacl#inversePath")]
    (into #{}
          (map #(.getObject ^Triple %))
          (.toList (.find (.getGraph shapes) Node/ANY inverse-path Node/ANY)))))

(defn- touched
  "The nodes of the Graph `union` that the plain changes `made` touch, to be
  validated: the subject of each changed triple, and for a blank node the
  named resources that it hangs off, since their shapes cover it.

  The resource that a changed triple points to is touched too when its
  property is one of `linked` (see linked-properties), e.g. a sense that a
  synset no longer points to."
  [^Graph union linked prefixes made]
  (->> (convert/triples (mapcat #(concat (:retract %) (:add %)) made)
                        prefixes)
       (mapcat (fn [^Triple t]
                 (let [s (.getSubject t)
                       o (.getObject t)]
                   (cond-> (if (.isBlank s)
                             (vec (owners union s))
                             [s])
                     (and (.isURI o)
                          (contains? linked (.getPredicate t)))
                     (conj o)))))
       (distinct)))

(defn validate-changes
  "Validate the `changes` to the dn: graph of `db`, a db of a Dataset,
  against the editorial shapes, without writing anything, in a read
  transaction. Returns the same result map as `validate`.

  The changes are made in order on a copy in memory of the dn: graph (see
  db.change/apply-change!), so each has to match exactly once in the graph
  that the ones before it leave. The copy then gets the values that the
  release build derives (see derived/derive!). Then every node that the
  changes touch is validated in the union of the graphs. A result that a
  node already had before the changes is left out.

  The changes of `base` are made first, in the same way, and aren't
  validated. They are changes that are accepted already, e.g. the ones
  merged since the release that the db holds.

  With a `deadline`, a time in milliseconds as System/currentTimeMillis
  returns it, the validation throws a TimeoutException once that time has
  passed. It looks at the time before each node, so that work which a
  caller has given up on doesn't go on."
  ([db changes]
   (validate-changes db [] changes))
  ([db base changes]
   (validate-changes db base changes nil))
  ([{:keys [^Dataset dataset prefixes] :as db} base changes deadline]
   (txn/with-read-transaction db
     (let [shapes  @editorial-shapes
           dsg     (.asDatasetGraph dataset)
           dn      (NodeFactory/createURI prefix/dn-uri)
           ;; one copy holds the base, and one on top of it the changes
           based   (Delta. (.getGraph dsg dn))
           base-db (graph-db based prefixes)
           _       (->> (mapv #(db.change/apply-change! base-db %) base)
                        (derived/derive! base-db))
           delta   (Delta. based)
           dn-db   (graph-db delta prefixes)
           made    (mapv #(db.change/apply-change! dn-db %) changes)
           _       (derived/derive! dn-db made)
           union   (.getUnionGraph (with-graph dsg dn delta))
           before  (graph-db (.getUnionGraph (with-graph dsg dn based))
                             prefixes)
           after   (graph-db union prefixes)
           found   (fn [db node]
                     (remove link-result?
                             (:results (validate-node db shapes node))))
           ;; a node is only validated as it was when it has results now
           brought (fn [node]
                     (when (and deadline
                                (< deadline (System/currentTimeMillis)))
                       (throw (TimeoutException. "The check took too long")))
                     (when-some [now (not-empty (found after node))]
                       (remove (set (found before node)) now)))
           results (into []
                         (mapcat brought)
                         (touched union (linked-properties shapes) prefixes
                                  made))]
       {:conforms? (empty? results)
        :results   results}))))

(defn check-changes
  "What validate-changes says about the `changes` to the dn: graph of `db`
  on top of the `base`, with its `deadline`, or a map of the :error and the
  :change when one of them can't be made, in the base or in the changes."
  ([db base changes]
   (check-changes db base changes nil))
  ([db base changes deadline]
   (try
     (validate-changes db base changes deadline)
     (catch clojure.lang.ExceptionInfo e
       {:error  (ex-message e)
        :change (:change (ex-data e))}))))

(def baseline-resource
  "schemas/internal/shapes-baseline.edn")

(def baseline
  "Known violation counts per property shape, i.e. the accepted status quo.
  Counts *exceeding* the baseline indicate a regression; counts below it mean
  data was fixed (update the baseline file accordingly)."
  (delay (some-> (io/resource baseline-resource) slurp edn/read-string)))

(defn by-shape
  "Frequencies of violation `results` grouped by their source property shape."
  [results]
  (frequencies (map :source-shape results)))

(defn exceeding-baseline
  "The part of a `by-shape` frequency map exceeding the `baseline`, as a map of
  shape to [baseline-count actual-count]. Empty when nothing regressed."
  [by-shape baseline]
  (into {}
        (keep (fn [[shape n]]
                (let [m (get baseline shape 0)]
                  (when (> n m)
                    [shape [m n]]))))
        by-shape))

(defn against-baseline
  "Add :exceeded to a validation `result` by comparing its :sh/Violation
  results to the known `baseline`; warnings never count against it.
  Also adds :violations (the blocking result count) for logging purposes."
  [result]
  (let [violations (:sh/Violation (shacl/by-severity result))]
    (assoc result
      :violations (count violations)
      :exceeded (exceeding-baseline (by-shape violations) @baseline))))

(defn validate-db
  "Validate the asserted (base) graph of `db` against the default shapes within a
  read transaction, log a summary via Telemere, and return the result map with
  added :violations and :exceeded keys comparing blocking violation counts to
  the known baseline (warnings surface in the logged counts only).

  Non-fatal by design: a bootstrap/CI check, not (yet) an acceptance gate.
  Logs :error when the baseline is exceeded, :warn on known violations, and
  :info when the graph conforms."
  [db]
  ;; Called async at boot from dk.cst.dannet.web.instance; deliberately
  ;; non-fatal so a validation problem can never take the service down.
  (let [{:keys [violations exceeded] :as result}
        (against-baseline (validate (:base db)))]
    (t/log! {:level (cond (seq exceeded) :error
                          (not (:conforms? result)) :warn
                          :else :info)
             :id    :dannet.shapes/validate
             :data  {:conforms?  (:conforms? result)
                     :violations violations
                     :by-shape   (by-shape (:results result))
                     :exceeded   exceeded}}
            "SHACL validation of asserted graph")
    result))

(defn validate-inferred-db
  "Validate the inference graph of `db` against the inferred shape set within a
  read transaction, log a summary via Telemere, and return the result map.

  EXPENSIVE and opt-in by design (never wired into boot): SHACL validation
  traverses the entire inference graph, forcing materialization of inferred
  triples. Expect this to take a long time on the full dataset."
  [db]
  (let [result (validate (:inference db) @inferred-shapes)
        counts (by-shape (:results result))]
    (t/log! {:level (if (:conforms? result) :info :warn)
             :id    :dannet.shapes/validate-inferred
             :data  {:conforms?  (:conforms? result)
                     :violations (count (:sh/Violation
                                          (shacl/by-severity result)))
                     :by-shape   counts}}
            "SHACL validation of inferred graph")
    result))

(def schema-graph
  "The schemas that DanNet loads (prefix/schema-uris) as one graph, parsed once."
  (delay (.getGraph ^Model (db/->schema-model prefix/schema-uris))))

(def unschematized-predicates
  "Predicates that the DanNet graph may use although no loaded schema gives
  them a label: the VoID and schema.org vocabularies are not loaded."
  #{"http://rdfs.org/ns/void#triples"
    "http://schema.org/email"})

(defn undefined-predicates
  "The predicates in the `data` graph that the `schema` graph gives no
  rdfs:label, e.g. a dn: predicate written in place of a dns: one.

  The unschematized-predicates and the RDF container properties rdf:_1,
  rdf:_2, ... are not included."
  [^Graph data ^Graph schema]
  (let [label (NodeFactory/createURI "http://www.w3.org/2000/01/rdf-schema#label")]
    (->> (iterator-seq (.find data Node/ANY Node/ANY Node/ANY))
         (map #(.getPredicate ^Triple %))
         (distinct)
         (remove #(.contains schema ^Node % label Node/ANY))
         (map str)
         (remove unschematized-predicates)
         (remove #(re-matches #"http://www\.w3\.org/1999/02/22-rdf-syntax-ns#_\d+" %))
         (sort))))

(defn validate-export!
  "Validate the exported Turtle file at `path` (a plain .ttl on disk) against
  the default base shapes, comparing :sh/Violation counts to the known
  baseline. A release gate: throws ex-info when violations exceed the
  baseline, or when the file uses predicates that no loaded schema defines
  (see undefined-predicates); warnings and baselined violations only log.

  Returns the result map with added :violations, :exceeded and :undefined
  keys when the gate passes."
  [path]
  ;; Loads the artifact into a fresh in-memory graph so the gate validates
  ;; exactly what ships, not the live TDB2 graph it was exported from.
  (let [path      (str path)
        graph     (RDFDataMgr/loadGraph path)
        undefined (undefined-predicates graph @schema-graph)
        {:keys [violations exceeded] :as result}
        (against-baseline (validate (theo/db graph {:prefixes prefix/prefixes})))]
    (t/log! {:level (cond (or (seq exceeded) (seq undefined)) :error
                          (not (:conforms? result)) :warn
                          :else :info)
             :id    :dannet.shapes/validate-export
             :data  {:path       path
                     :conforms?  (:conforms? result)
                     :violations violations
                     :exceeded   exceeded
                     :undefined  undefined}}
            "SHACL validation of exported artifact")
    (when (seq exceeded)
      (throw (ex-info (str "SHACL violations exceed baseline in " path)
                      {:path     path
                       :exceeded exceeded})))
    (when (seq undefined)
      (throw (ex-info (str "Predicates without a schema definition in " path)
                      {:path      path
                       :undefined undefined})))
    (assoc result :undefined undefined)))

(comment
  ;; Inspect the currently accepted violation counts.
  @baseline

  ;; The shapes and baseline are parsed once into delays, so after editing
  ;; the .ttl shape files or the baseline EDN, reload this ns to pick them up.
  (require 'dk.cst.dannet.db.shapes :reload)
  #_.)
