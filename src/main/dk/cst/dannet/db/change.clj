(ns dk.cst.dannet.db.change
  "Changes (see dk.cst.dannet.change) resolved and made in the db of the
  graph that changes write to, the dn: graph in DanNet.

  A change resolves when the patterns of its :where and :retract match
  exactly once. A change that a later release has made stale then fails
  instead of touching the wrong node, and so does one whose patterns find
  duplicate blank nodes, which in DanNet point to an import bug.

  The changes of a change file are resolved in the same way when an editor
  loads the file (see pending)."
  (:require [clojure.string :as str]
            [dk.cst.theophrastus :as theo]
            [dk.cst.theophrastus.convert :as convert]
            [dk.cst.theophrastus.term :as term]
            [dk.cst.theophrastus.txn :as txn]
            [dk.cst.dannet.change :as change]
            [dk.cst.dannet.db.derived :as derived]
            [dk.cst.dannet.prefix :as prefix])
  (:import [org.apache.jena.graph Triple]
           [org.apache.jena.query Query]
           [org.apache.jena.sparql.syntax ElementTriplesBlock]))

(defn- values-by-property
  "The values of the blank `node` in the graph `g`, as a map of a property
  to a set of values."
  [g node]
  (reduce (fn [m [_ p v]] (update m p (fnil conj #{}) v))
          {}
          (theo/triples g [node '_ '_])))

(defn own-parts
  "What removes the entries `ids` from the graph `g` by the `rules`, when
  the entries in `gone` are the ones that go in all: a map of the :triples,
  the :nodes and the :references, as removal-parts has them."
  [g gone ids {:keys [links derived] :as rules}]
  (let [own      (mapcat #(theo/triples g [% '_ '_]) ids)
        nodes    (into {}
                       (for [[s p node] own
                             :when      (term/blank-node? node)]
                         [node {:subject  s
                                :property p
                                :values   (values-by-property g node)}]))
        ;; a blank node belongs to the entries that hold it
        stays?   (fn [s]
                   (not-any? gone (if (term/blank-node? s)
                                    (map first (theo/triples g ['_ '_ s]))
                                    [s])))
        incoming (for [x ids
                       t (theo/triples g ['_ '_ x])
                       :when (stays? (first t))]
                   t)
        part?    (fn [[_ p _]] (or (contains? links p) (contains? derived p)))]
    {:triples    (into #{}
                       (map vec)
                       (concat own
                               (filter part? incoming)
                               (for [[node {:keys [values]}] nodes
                                     [p vs] values
                                     v      vs]
                                 [node p v])))
     :nodes      nodes
     :references (frequencies (map second (remove part? incoming)))}))

(defn removal-parts
  "What removes the entry `id` from the dn: graph `g` by the `rules`, as a
  map of the parts that an editor chooses between. Nil when no triple of
  the graph names the entry.

  The rules have the properties that are :links and the ones that are
  :derived. An entry goes with what it holds by a link, e.g. a word with
  its senses. The parts are:

  - :triples, the triples of them all, with the values of their blank nodes
    and with the links and the derived triples that point to them;
  - :nodes, the places of those blank nodes (see change/locate-nodes);
  - :references, how many triples of other entries point to them, as a map
    of a property to a number. A change that unreferences them retracts
    those (see resolve-change);
  - :orphans, the entries that hold nothing by a link once the entry is
    gone, e.g. the synset of the last sense of a word, each with the same
    parts of its own."
  [g id {:keys [links] :as rules}]
  (let [held    (fn [x p] (map peek (theo/triples g [x p '_])))
        ids     (distinct (tree-seq some? #(mapcat (partial held %) links) id))
        gone    (set ids)
        ;; TODO: an orphan is found from the data alone. A word whose other
        ;; sense is already pending removal isn't offered when its last
        ;; sense goes, and the check reports it afterwards.
        orphans (distinct (for [x       ids
                                [h p _] (theo/triples g ['_ '_ x])
                                :when   (and (contains? links p)
                                             (not (contains? gone h))
                                             (every? gone (held h p)))]
                            h))
        parts   (own-parts g gone ids rules)]
    (when (seq (:triples parts))
      (assoc parts
        :orphans (into {}
                       (for [h orphans]
                         [h (own-parts g (conj gone h) [h] rules)]))))))

;; TODO: the other graphs point to words, senses and synsets too, e.g. by
;; owl:sameAs, dns:linkedSense and dns:linkedSynset, and senses have
;; sentiments there. A change only writes to dn:, so those stay when an
;; entry is removed, and the removal wizard doesn't mention them.
(defn references
  "How many triples of other entries point to each of the entries `ids` in
  the graph `g`, by the `rules` (see removal-parts), when all of `ids` go: a
  map of an entry to a map of a property to a number. An entry that nothing
  points to is left out."
  [g ids rules]
  (let [gone (set ids)]
    (into {}
          (for [id    ids
                :let  [counts (:references (own-parts g gone [id] rules))]
                :when (seq counts)]
            [id counts]))))

(defn referring
  "The triples of the graph `g` that refer to the resources `ids`, a set:
  every triple that points to one of them. A blank node that only points to
  them by that property is of no use without them, so every triple that
  names it is among them too."
  [g ids]
  (let [incoming (mapcat #(theo/triples g ['_ '_ %]) ids)
        whole?   (fn [[node q _]]
                   (and (term/blank-node? node)
                        (every? ids (map peek (theo/triples g [node q '_])))))
        nodes    (distinct (map first (filter whole? incoming)))]
    (into #{}
          (map vec)
          (concat incoming
                  (mapcat (fn [node]
                            (concat (theo/triples g [node '_ '_])
                                    (theo/triples g ['_ '_ node])))
                          nodes)))))

(defn- where-query
  "A SELECT query of the [s p o] `patterns`, built from Jena nodes with
  `prefixes` for keywords, so that no value has to be escaped as SPARQL."
  ^Query [patterns prefixes]
  (let [block (ElementTriplesBlock.)]
    (doseq [pattern patterns]
      (let [[s p o] (map #(convert/node % prefixes) pattern)]
        (.addTriple block (Triple/create s p o))))
    (doto (Query.)
      (.setQuerySelectType)
      (.setQueryResultStar true)
      (.setQueryPattern block))))

(defn- fresh-nodes
  "A map of each blank node label that the `change` makes to a label that
  no other node has."
  [change]
  (into {}
        (map (fn [label] [label (symbol (str "_" (random-uuid)))]))
        (change/new-nodes change)))

(defn- joined
  "The `patterns`, which each have a ?variable, in groups that share none
  with each other."
  [patterns]
  (let [variables #(filter change/variable? %)
        root      (fn [parents v]
                    (let [parent (get parents v v)]
                      (if (= parent v) v (recur parents parent))))
        parents   (reduce (fn [parents pattern]
                            (let [[v & vs] (variables pattern)]
                              (reduce #(assoc %1 (root %1 %2) (root %1 v))
                                      parents
                                      vs)))
                          {}
                          patterns)]
    (vals (group-by #(root parents (first (variables %))) patterns))))

(defn- missing-entries
  "The entries of DanNet that the `change` adds a triple to, but that `db`
  doesn't have and the change doesn't make."
  [db {:keys [add] :as change}]
  (->> (map first add)
       (filter #(and (keyword? %) (= "dn" (namespace %))))
       (remove (change/made change))
       (distinct)
       (remove #(seq (theo/triples db [% '_ '_])))))

(defn bindings
  "What the ?variables and the new blank nodes of the `change` stand for in
  `db`, as a map. The patterns of its :where and :retract together have to
  match exactly once, and each ?variable takes its value in that match. Each
  blank node that the change makes gets a label of its own.

  Throws when the change has problems (see change/problems), doesn't match
  exactly once, or makes an entry that `db` already has (see change/made).
  It doesn't match either when it adds a triple to an entry of DanNet that
  `db` doesn't have, e.g. one that was removed since the change was made.
  The patterns are looked up in parts that share no ?variable, since Jena
  nests an iterator for each pattern of a query, and the thousands of a
  removal overflow the stack."
  [{:keys [prefixes] :as db} {:keys [where retract] :as change}]
  (when-some [problems (not-empty (change/problems change))]
    (throw (ex-info (str "Not a valid change: "
                         (str/join ", " (distinct (map (comp name :problem)
                                                       problems))))
                    {:change change :problems problems})))
  ;; A new entry's ID can be taken already, e.g. when two branches give out
  ;; the same number. Only the graph shows that.
  (when-some [entries (seq (filter #(seq (theo/triples db [% '_ '_]))
                                   (change/made change)))]
    (throw (ex-info "The change makes an entry that the data already has"
                    {:change change :entries entries})))
  (let [plain?    (fn [pattern] (not-any? change/variable? pattern))
        patterns  (into (vec where) retract)
        parts     (concat (partition-all 200 (filter plain? patterns))
                          (joined (remove plain? patterns)))
        solutions (map #(theo/q db (where-query % prefixes)) parts)
        ;; a triple that the change adds builds on the entry that it is about
        n         (if (seq (missing-entries db change))
                    0
                    (reduce * (map count solutions)))]
    (if (= 1 n)
      (apply merge (fresh-nodes change) (map first solutions))
      (throw (ex-info (if (zero? n)
                        (str "The data doesn't have what this change removes "
                             "or builds on (the data may have changed since "
                             "the change was made)")
                        (str "The data has what this change removes or "
                             "builds on " n " times, so it isn't clear which "
                             "is meant"))
                      {:change change :matches n})))))

;; TODO: what a change unreferences is resolved when the change is made, so
;; a release can retract more or fewer triples than the editor counted.
;; Should the merge of a change file freeze the list?
(defn resolve-change
  "The `change` as a plain change in `db`, with its ?variables and its new
  blank nodes as the `names` say, which are its bindings in `db` when none
  are given. It retracts the triples that refer to what the change
  unreferences (see referring)."
  ([db change]
   (resolve-change db change (bindings db change)))
  ([db {:keys [unreference] :as change} names]
   (let [others (some->> (seq unreference) (set) (referring db))]
     (cond-> (change/rename (select-keys change [:add :retract]) names)
       (seq others) (update :retract (fnil into #{}) others)))))

(defn- placed-nodes
  "The labels of the blank nodes that the `change` makes, as a map of each
  label to one that starts with `place`, a name for the change, e.g. _b1 to
  _2026-12-07T1015-changes.0.b1."
  [change place]
  (into {}
        (map (fn [label]
               [label (symbol (str "_" place "." (subs (name label) 1)))]))
        (change/new-nodes change)))

(defn apply-change!
  "Make the `change` in `db` in one write transaction, resolved as
  resolve-change does it, and return the plain change that was made.

  With a `place`, a name for the change, each blank node that it makes is
  named after the place (see placed-nodes). Without, each gets a label that
  no other node has."
  ([db change]
   (apply-change! db change nil))
  ([db change place]
   (txn/with-write-transaction db
     (let [names (cond-> (bindings db change)
                   place (merge (placed-nodes change place)))
           {:keys [retract add] :as plain} (resolve-change db change names)]
       (theo/retract! db (vec retract))
       (theo/transact! db (vec add))
       plain))))

(defn layer
  "A buffered db of `db`, a db of a Dataset, with the `changes` made in its
  dn: graph in order (see apply-change!), and with the values that the
  release build derives from them (see derived/derive!). Returns a map of
  the :db and of the plain changes that were :made.

  `db` itself doesn't change, since a buffered db keeps what is written to
  it in memory. With `places`, a name for each of the changes, the blank
  nodes that the changes make have the same labels whenever the layer is
  made."
  ([db changes]
   (layer db changes nil))
  ([db changes places]
   {:pre [(or (nil? places) (= (count changes) (count places)))]}
   (let [layer (theo/buffered db)
         dn    (theo/named-graph layer prefix/dn-graph)
         made  (mapv #(apply-change! dn %1 %2)
                     changes
                     (or places (repeat nil)))]
     (derived/derive! dn made)
     {:db layer :made made})))

(defn- place
  "The place of the blank `node` in the graph `g`, as change/locate-nodes
  takes it."
  [g node]
  (let [[s p] (first (theo/triples g ['_ '_ node]))]
    {:subject s :property p :values (values-by-property g node)}))

(defn pending
  "The `changes` of a change file as the pending work of an editor of the
  graph `g`: a map of the :changes and the :nodes, the place of each blank
  node in them. It is the reverse of change/locate-nodes.

  A ?variable becomes what it stands for, so a blank node of the data goes
  by its label. A blank node that a change makes gets a label as a session
  gives one (see change/relabelled) and a place that is :new?. The changes
  are made in order on a copy of the graph in memory, so each has to match
  what the ones before it leave (see bindings)."
  [g changes]
  (txn/with-read-transaction g
    (let [copy (theo/buffered g)]
      (reduce
        (fn [{:keys [nodes] :as work} change]
          ;; the bindings come first, since they throw on a change that
          ;; has problems
          (let [found  (bindings copy change)
                labels (change/relabelled nodes (change/new-nodes change))
                names  (merge found labels)
                bound  (change/rename (dissoc change :where) names)
                made   (set (vals labels))
                {:keys [retract add]} (resolve-change copy change names)]
            (theo/retract! copy (vec retract))
            (theo/transact! copy (vec add))
            (-> work
                (update :changes conj bound)
                (update :nodes into (filter (comp made key))
                        (change/new-places bound))
                (update :nodes into
                        (for [[k node] names
                              :when    (and (change/variable? k)
                                            (term/blank-node? node)
                                            (not (contains? nodes node)))]
                          [node (place g node)])))))
        {:changes [] :nodes {}}
        changes))))
