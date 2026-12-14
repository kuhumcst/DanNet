(ns dk.cst.dannet.change
  "Changes to the DanNet data, as data: what an editor proposes and what a
  release applies. doc/change-files.md describes the format in full.

  A change is a map of up to four keys. The patterns of :where lead to what
  it touches, :retract and :add are sets of triples, and :unreference is a
  set of resources that nothing shall refer to. The patterns of :where and
  :retract together have to match exactly once in the dn: graph, or the
  change fails (see dk.cst.dannet.db.change).

  The pending changes of an editor are a vector of changes, one for each
  edit. They name a blank node by its label, where a change file finds it
  with a pattern. locate-nodes turns the first into the second, and
  dk.cst.dannet.db.change/pending does the reverse."
  (:refer-clojure :exclude [replace])
  (:require [clojure.edn :as edn]
            [clojure.string :as str]
            [dk.cst.theophrastus.term :as term]
            [dk.cst.dannet.prefix :as prefix]))

(defn variable?
  "Is `x` a ?variable?"
  [x]
  (and (symbol? x) (= \? (first (name x)))))

(defn- iri?
  "Is `x` an IRI, as a keyword with one of DanNet's prefixes or in angle
  brackets?"
  [x]
  (or (and (qualified-keyword? x)
           (contains? prefix/prefixes (keyword (namespace x))))
      (term/iri-string? x)))

(defn triple-form?
  "Is `x` an [s p o] vector of terms?"
  [x]
  (and (vector? x) (= 3 (count x)) (not-any? coll? x)))

(defn temporary?
  "Is `x` the temporary ID of a new entry, e.g. :dn/new-synset-1? Any dn:
  IRI that starts with new- is, so that none of them ends up in the data."
  [x]
  (cond
    (keyword? x) (and (= "dn" (namespace x))
                      (str/starts-with? (name x) "new-"))
    (string? x) (str/starts-with? x (str "<" prefix/dn-uri "new-"))
    :else false))

(def temporary-name
  "The name of a temporary ID as the source of a pattern: new-, the kind of
  entry and a number, e.g. new-synset-1. It is the form that the editor
  writes and that accept gives a permanent ID."
  "new-([a-z]+)-(\\d+)")

(defn- temporary-kind
  "The kind of entry that the temporary ID `x` is of, e.g. \"synset\", or
  nil when `x` isn't a keyword of the form of temporary-name."
  [x]
  (when (keyword? x)
    (second (re-matches (re-pattern temporary-name) (name x)))))

;; TODO: the dn: graph also has blank nodes that nothing points to, mostly
;; owl:NegativePropertyAssertion nodes, and no change can reach them. To
;; edit them, a pattern with an IRI as its object would have to root its
;; subject too, with a cap on the matches, since such a pattern can match
;; many nodes. validate-changes would have to check such a node itself.
(defn- reached
  "The objects of the `triples` that are a `node?` and that a chain of the
  triples reaches from a subject that is a `root?`, through such objects."
  [triples root? node?]
  (loop [found #{}]
    (let [found' (into found
                       (keep (fn [[s _ o]]
                               (when (and (node? o) (or (root? s) (found s)))
                                 o)))
                       triples)]
      (if (= found found')
        found
        (recur found')))))

(defn new-nodes
  "The labels of the blank nodes that the `change` makes, as a set: the
  blank node labels in its :add."
  [{:keys [add]}]
  (into #{}
        (comp (filter triple-form?) cat (filter term/blank-node?))
        add))

(def change-keys
  "The keys that a change can have, in the order that a change file has
  them."
  [:where :retract :add :unreference])

(defn assert-known
  "Throw when the map `m`, which the message calls `what`, has a key that
  isn't in `known`.

  Such a key comes from a newer version of DanNet. A reader that skipped it
  would lose what it says, and so would a writer that left it out."
  [what m known]
  (when-some [unknown (seq (remove (set known) (keys m)))]
    (throw (ex-info (str what " has a key that this version of DanNet doesn't"
                         " know: " (str/join ", " (map pr-str unknown)))
                    {:keys unknown}))))

(defn- well-formed-problems
  "The problems of the `change`, a map whose keys hold collections (see
  problems)."
  [{:keys [where retract add unreference] :as change}]
  (let [triples  (filter triple-form? (concat where retract add))
        patterns (filter triple-form? (concat where retract))
        rooted   (reached patterns iri? variable?)
        linked   (reached (filter triple-form? add)
                          (some-fn iri? variable?)
                          term/blank-node?)
        bound    (into #{} (comp cat (filter variable?)) patterns)]
    (into []
          cat
          [(for [k     (keys change)
                 :when (not (some #{k} change-keys))]
             {:problem :unknown-key :key k})
           (when (and (empty? retract) (empty? add) (empty? unreference))
             [{:problem :nothing-to-change}])
           (for [x     unreference
                 :when (not (iri? x))]
             {:problem :not-a-resource :resource x})
           (for [t     (concat where retract add)
                 :when (not (triple-form? t))]
             {:problem :not-a-triple :triple t})
           (for [[s p o :as t] triples
                 :let          [node? (some-fn variable? term/blank-node?)]
                 problem       [(when-not (or (iri? s) (node? s))
                                  :not-a-subject)
                                (when-not (iri? p) :not-a-predicate)
                                ;; any other value is taken for a literal
                                (when (or (nil? o)
                                          (and (ident? o)
                                               (not (or (iri? o) (node? o)))))
                                  :not-an-object)]
                 :when         problem]
             {:problem problem :triple t})
           (for [x     (distinct (concat unreference (apply concat triples)))
                 :when (and (temporary? x) (not (temporary-kind x)))]
             {:problem :not-a-temporary-id :id x})
           (for [t     patterns
                 :when (some term/blank-node? t)]
             {:problem :blank-node :triple t})
           (for [[s :as t] patterns
                 :when     (and (variable? s) (not (rooted s)))]
             {:problem :unrooted-variable :variable s :triple t})
           (for [v     (distinct (filter variable? (apply concat add)))
                 :when (not (bound v))]
             {:problem :unbound-variable :variable v})
           (for [node  (sort (new-nodes change))
                 :when (not (linked node))]
             {:problem :unlinked-node :node node})])))

(defn problems
  "The problems of the `change`, as maps of a :problem and what it concerns,
  e.g. [{:problem :unbound-variable :variable ?g}], or an empty vector when
  it has none. doc/change-files.md says what a change can hold.

  It takes anything, e.g. a change from a file that someone wrote by hand:
  a value that isn't a map, or a key whose value isn't a collection, is a
  problem and nothing worse."
  [change]
  (if-not (map? change)
    [{:problem :not-a-change}]
    (let [scalar (for [k     change-keys
                       :when (and (some? (get change k))
                                  (not (coll? (get change k))))]
                   k)]
      (into (mapv #(hash-map :problem :not-a-collection :key %) scalar)
            (well-formed-problems (apply dissoc change scalar))))))

(defn rename
  "The `change` with its terms renamed as the map `names` says, e.g. a
  temporary ID to another one. That goes for the terms of its triples and
  for the resources that it unreferences."
  [change names]
  (let [named #(get names % %)]
    (into {}
          (map (fn [[k xs]]
                 [k (if (= k :unreference)
                      (into #{} (map named) xs)
                      (into (if (= k :where) [] #{})
                            (map #(mapv named %))
                            xs))]))
          change)))

(defn- node-patterns
  "The patterns that find the blank node at `place` as `?node`: the :subject
  and :property that hold it, and each of its `values` that the change
  doesn't name in `retracted`, as pairs of a property and a value."
  [{:keys [subject property] :as place} ?node values retracted]
  (into [[subject property ?node]]
        ;; sorted, so that the same change always has the same :where
        (sort-by pr-str (for [[p vs] values
                              v      vs
                              :when  (not (contains? retracted [p v]))]
                          [?node p v]))))

(defn- locate
  "The `change` with its blank nodes located by patterns, when `nodes` has
  the place of each and `values` has the values of each at that point."
  [nodes values {:keys [where retract add] :as change}]
  (let [labels (->> (concat retract add)
                    (mapcat (juxt first peek))
                    (filter #(contains? nodes %))
                    (distinct))
        ?node  (zipmap labels
                       (cons '?node
                             (map #(symbol (str "?node" %)) (iterate inc 2))))
        rename (fn [triples]
                 (into #{}
                       (map (fn [[s p o]] [(get ?node s s) p (get ?node o o)]))
                       triples))
        find   (fn [label]
                 (node-patterns (get nodes label)
                                (?node label)
                                (get values label)
                                (into #{}
                                      (keep (fn [[s p o]]
                                              (when (= s label) [p o])))
                                      retract)))]
    (if (empty? labels)
      change
      (cond-> (assoc (select-keys change [:unreference])
                :where (into (vec where) (mapcat find) labels))
        (seq retract) (assoc :retract (rename retract))
        (seq add) (assoc :add (rename add))))))

(defn- changed-values
  "The `values` of blank nodes, as a map of a label to a map of a property
  to a set of values, with the triples of `retract` and `add` made."
  [values retract add]
  (as-> values m
        (reduce (fn [m [s p o]] (update-in m [s p] disj o)) m retract)
        (reduce (fn [m [s p o]] (update-in m [s p] (fnil conj #{}) o)) m add)))

(defn unreferenced
  "The resources that the `changes` unreference, as a set."
  [changes]
  (into #{} (mapcat :unreference) changes))

(defn net
  "The plain `changes` taken together, as one change of the triples to :add and
  to :retract. A triple that a change adds and a later one retracts cancels
  out, and so does the other way round; within a change, the retractions come
  first, as in a SPARQL update. The resources that they unreference are kept
  under :unreference when there are some."
  [changes]
  (letfn [(retract* [{:keys [add] :as acc} t]
            (if (contains? add t)
              (update acc :add disj t)
              (update acc :retract conj t)))
          (add* [{:keys [retract] :as acc} t]
            (if (contains? retract t)
              (update acc :retract disj t)
              (update acc :add conj t)))]
    (cond-> (reduce (fn [acc {:keys [add retract]}]
                      (reduce add* (reduce retract* acc retract) add))
                    {:add #{} :retract #{}}
                    changes)
      (some :unreference changes)
      (assoc :unreference (unreferenced changes)))))

(defn typed
  "The named subjects that the `triples` give a type, as a set."
  [triples]
  (into #{}
        (keep (fn [[s p _]]
                (when (and (keyword? s) (= p :rdf/type))
                  s)))
        triples))

(defn removed
  "The entries that the `change` removes as a whole, as a set: the named
  subjects whose type it retracts.

  No other edit retracts a type, since the rules of the editor keep it fixed
  (see :fixed in dk.cst.dannet.editable). A change that does retracts every
  triple of the data that names the entry (see
  dk.cst.dannet.db.change/removal-parts)."
  [{:keys [retract] :as change}]
  (typed retract))

(defn made
  "The entries that the `change` makes, as a set: the named subjects whose
  type it adds without retracting one. The data can't have such an entry
  already (see dk.cst.dannet.db.change/resolve-change)."
  [{:keys [retract add] :as change}]
  (into #{} (remove (typed retract)) (typed add)))

(defn- gather
  "The pending `changes` with the ones that name the same thing that is
  `new?` taken together as one change (see net), in the place of the first
  of them. Two changes are also taken together when a third one names a new
  thing of each, e.g. a new word and its new sense."
  [changes new?]
  (let [names  (fn [{:keys [retract add]}]
                 (into #{}
                       (comp (mapcat (juxt first peek)) (filter new?))
                       (concat retract add)))
        ;; each new thing with all the ones that it shares a change with
        groups (reduce (fn [groups named]
                         (let [group (into named (mapcat groups) named)]
                           (into groups (map #(vector % group)) group)))
                       {}
                       (map names changes))
        group  #(some-> (first (names %)) groups)
        parts  (group-by group changes)
        whole  (fn [change]
                 (let [together (some->> (group change) (get parts))]
                   (if (next together)
                     (into {} (filter (comp seq val)) (net together))
                     change)))]
    ;; each part becomes the whole, which is then kept once
    (remove empty? (distinct (map whole changes)))))

;; TODO: the :where of a change pins every value of its node, so an accepted
;; change to another value of the node makes the change stale. It could pin
;; the values only when the property holds several nodes.
(defn locate-nodes
  "The pending `changes` as they can be applied, when `nodes` is a map of the
  label of each blank node in them to its place.

  A place is the :subject and :property that hold the node, and its :values
  in the data as a map of a property to a set of values. A change to such
  a node gets a ?variable for the label, and a :where with the place and
  with the values as the changes before it leave them.

  The changes that name a :new? node, which an editor has made, become one
  change. So do the ones that name a new entry, and the ones that name an
  entry which one of them removes as a whole, e.g. the removals of a word
  and of the synset of its sense, which retract the same triples."
  [changes nodes]
  (let [new?     #(:new? (get nodes %))
        removed? (into #{} (mapcat removed) changes)
        nodes    (into {} (remove (comp :new? val)) nodes)
        of-node? #(contains? nodes (first %))]
    (first
      (reduce (fn [[located values] {:keys [retract add] :as change}]
                [(conj located (locate nodes values change))
                 (changed-values values
                                 (filter of-node? retract)
                                 (filter of-node? add))])
              [[] (update-vals nodes :values)]
              (gather changes (some-fn new? temporary? removed?))))))

(defn try-read
  "The value of the EDN `text` of a change file, or of an answer about one,
  read with the tags of its literals. Nil when it can't be read, whatever it
  is: a text from outside comes from anyone, so reading one never throws."
  [text]
  (when (string? text)
    (try
      (edn/read-string {:readers {'rdf/langstring term/read-langstring
                                  'rdf/literal    term/read-literal}}
                       text)
      (catch #?(:clj Exception :cljs :default) _)
      ;; brackets nested too deep for the reader
      #?(:clj (catch StackOverflowError _)))))

(def max-file-bytes
  "The most bytes that a change file may hold. The editor and the server
  both refuse a larger one."
  (* 1024 1024))

(def merged-keys
  "The keys of a merged file (see change.repository/read-merged)."
  [:release :files :changes])

(defn read-file
  "The EDN `text` of a change file as a map of its :changes and its :base,
  the changes that are made first, which only a text that is such a map
  has. Nil when the text isn't a change file (see try-read).

  Throws when the text is a merged file. Throws too when the map has
  another key, with a message that names the key (see assert-known)."
  [text]
  (let [body     (try-read text)
        changes? #(and (vector? %) (every? map? %))
        {:keys [base changes] :as file} (if (map? body)
                                          body
                                          {:changes body})]
    (when (and (changes? changes) (or (nil? base) (changes? base)))
      (when (every? #(contains? file %) merged-keys)
        (throw (ex-info "The file is a merged file, not a change file" {})))
      (assert-known "The file" file [:changes :base])
      file)))

(defn- triples-text
  "The `triples` under a key of a change as EDN text: the patterns of a
  :where in their order, and a set of triples sorted, so that a change
  always has the same text."
  [triples]
  (if (set? triples)
    (str "#{" (str/join " " (sort (map pr-str triples))) "}")
    (pr-str triples)))

(defn- change-text
  "The `change` as EDN text, with each of its keys on a line of its own and
  their values in a column."
  [change]
  (let [ks    (filter #(contains? change %) change-keys)
        width (apply max 0 (map #(count (str %)) ks))
        pad   #(apply str % (repeat (- width (count (str %))) " "))]
    (str "{"
         (str/join "\n  "
                   (map #(str (pad %) " " (triples-text (get change %))) ks))
         "}")))

(defn file-text
  "The `changes` as the EDN text of a change file, each on lines of its
  own."
  [changes]
  (str "[" (str/join "\n " (map change-text changes)) "]"))

(defn submission
  "The pending `changes` as they are submitted: the EDN text of a change
  file, with their blank nodes located by `nodes` (see locate-nodes)."
  [changes nodes]
  (file-text (locate-nodes changes nodes)))

;; An edit made twice is made once, so that a field which enters its value
;; twice, e.g. on Enter and again as it loses the focus, leaves one change.
;; TODO: should a keyword and the same IRI in angle brackets count as one
;; value here? They are compared as they are written.

(defn with-change
  "The pending `changes` with the `change` made, once: as a change of its
  own, or by dropping an earlier change that is its `opposite`."
  [changes change opposite]
  (cond
    (some #{opposite} changes) (into [] (remove #{opposite}) changes)
    (some #{change} changes) (vec changes)
    :else (conj (vec changes) change)))

(defn add
  "The pending `changes` with the triple `t` added: as a change of its own, or
  by dropping an earlier change that only retracted `t`."
  [changes t]
  (with-change changes {:add #{t}} {:retract #{t}}))

(defn retract
  "The pending `changes` with the triple `t` retracted: as a change of its own,
  or by dropping an earlier change that only added `t`."
  [changes t]
  (with-change changes {:retract #{t}} {:add #{t}}))

(defn replace
  "The pending `changes` with the triple `old` replaced by the triple `new`,
  as one change that retracts `old` and adds `new`.

  When an earlier change added `old`, that change adds `new` in its place,
  so that replacing a value twice leaves one change. It is dropped when it
  then retracts what it adds."
  [changes old new]
  (cond
    (some #(contains? (:add %) old) changes)
    (into []
          (comp (map (fn [{:keys [add] :as change}]
                       (if (contains? add old)
                         (assoc change :add (-> add (disj old) (conj new)))
                         change)))
                (remove (fn [{:keys [add retract]}]
                          (and (seq add) (= add retract)))))
          changes)

    (some #{{:retract #{old} :add #{new}}} changes)
    (vec changes)

    :else
    (conj (vec changes) {:retract #{old} :add #{new}})))

(defn without-triple
  "The pending `changes` without the ones that add or retract the triple
  `t`, which undoes the edit that `t` is part of. A change that unreferences
  what `t` points to retracts it too."
  [changes t]
  (into []
        (remove #(or (contains? (:add %) t)
                     (contains? (:retract %) t)
                     (contains? (:unreference %) (peek t))))
        changes))

(defn without-triples
  "The pending `changes` without the triples that are `named?`, a function
  of the key that a triple is under and the triple. A change keeps its
  other triples, and what it unreferences stays as it is."
  [changes named?]
  (let [others (fn [change]
                 (into (select-keys change [:unreference])
                       (keep (fn [[k triples]]
                               (when-let [kept (seq (remove #(named? k %)
                                                            triples))]
                                 [k (set kept)])))
                       (dissoc change :unreference)))]
    (into [] (comp (map others) (filter seq)) changes)))

(defn without-addition
  "The pending `changes` without the addition of the triple `t`. A change
  that only adds `t` is dropped, and one that does more keeps the rest, so
  that taking a value away puts nothing back."
  [changes t]
  (without-triples changes (fn [k t'] (and (= k :add) (= t' t)))))

(defn without-node
  "The pending `changes` without the triples that name the blank node
  `label` as a subject or an object. That takes a new node away, and it
  puts a removed one back. A change keeps its other triples, e.g. the ones
  of a new word that was made with the node."
  [changes label]
  (without-triples changes (fn [_ [s _ o]] (or (= s label) (= o label)))))

(defn without-entry
  "The pending `changes` without the edits to the entry `id`: the triples
  that it is the subject of, and the additions that point to it. That takes
  a new entry away.

  A retraction that points to the entry stays. It is an edit to the entry
  that had the link, whatever happens to the one that it pointed to."
  [changes id]
  (without-triples changes (fn [k [s _ o]]
                             (or (= s id)
                                 (and (= o id) (not= k :retract))))))

(defn retract-node
  "The pending `changes` with the blank node `label` removed from its
  `place`: the :subject and :property that hold it, and its :values as a
  map of a property to a set of values. One change retracts the node and
  all its values, and the changes made to the node before are dropped."
  [changes label {:keys [subject property values] :as place}]
  (conj (without-node changes label)
        {:retract (into #{[subject property label]}
                        (for [[p vs] values
                              v      vs]
                          [label p v]))}))

(defn new-places
  "The place of each blank node that the `change` makes, as a map of its
  label to the :subject and the :property that hold it. Such a place is
  :new? (see locate-nodes)."
  [{:keys [add] :as change}]
  (into {}
        (for [[s p o] add
              :when   (term/blank-node? o)]
          [o {:subject s :property p :new? true}])))

(defn temporary-ids
  "The temporary IDs in the `changes`, as a set."
  [changes]
  (into #{}
        (comp (mapcat (juxt :where :retract :add))
              cat
              (filter triple-form?)
              cat
              (filter temporary?))
        changes))

(defn temporary-id
  "A temporary ID for a new entry of the `kind`, e.g. \"synset\", that the
  pending `changes` don't have yet: :dn/new-synset-1, then :dn/new-synset-2."
  [changes kind]
  (->> (iterate inc 1)
       (map #(keyword "dn" (str "new-" kind "-" %)))
       (remove (temporary-ids changes))
       (first)))

(defn taken
  "The highest number of each kind of entry among the permanent IDs in the
  `text`, as a map, e.g. {\"synset\" 12} when :dn/synset-e12 is the last."
  [text]
  (reduce (fn [taken [_ kind n]]
            (update taken kind (fnil max 0) (parse-long n)))
          {}
          (re-seq #":dn/([a-z]+)-e(\d+)" text)))

(defn accept
  "The `text` of a change file with a permanent ID in place of each
  temporary one, e.g. :dn/synset-e13 for :dn/new-synset-1.

  Each kind counts on from its number in `taken`, a map as the taken
  function returns it, in the order of the temporary IDs. The e keeps the
  numbers apart from the ones that come from DSL."
  [text taken]
  (let [re        (re-pattern (str ":dn/" temporary-name))
        ids       (sort-by (fn [[_ kind n]] [kind (parse-long n)])
                           (distinct (re-seq re text)))
        permanent (into {}
                        (for [[kind ids] (group-by second ids)
                              [i [id]]   (map-indexed vector ids)]
                          [id (str ":dn/" kind "-e"
                                   (+ (get taken kind 0) i 1))]))]
    (str/replace text re (comp permanent first))))

(defn new-labels
  "Labels for new blank nodes that none of the `nodes` of the session has
  yet, e.g. _new3 as the first one after two new nodes."
  [nodes]
  (let [n (count (filter :new? (vals nodes)))]
    (map #(symbol (str "_new" (+ n % 1))) (range))))

(defn relabelled
  "A map of each of the `labels` of new blank nodes to a label that none of
  the `nodes` of the session has yet (see new-labels). The labels keep their
  order, with _new2 before _new10."
  [nodes labels]
  (zipmap (sort-by (juxt (comp count name) name) labels)
          (new-labels nodes)))

(defn with-file
  "The pending `work` of a session, a map of its :changes and its :nodes,
  with the `loaded` work of a change file after it (see
  dk.cst.dannet.db.change/pending).

  What a file calls its new things only means something inside the file. So
  a temporary ID that the pending changes have too gets another number, and
  each blank node that the file makes gets a label that no node of the
  session has. A change that the work already has is left out, since an edit
  made twice is made once."
  [{:keys [changes nodes] :as work} {loaded :changes places :nodes}]
  (let [ids    (reduce (fn [ids id]
                         (let [all (concat changes
                                           (map #(rename % ids) loaded))]
                           (assoc ids id (temporary-id all
                                                       (temporary-kind id)))))
                       {}
                       (sort (filter (temporary-ids changes)
                                     (temporary-ids loaded))))
        labels (relabelled nodes (for [[label {:keys [new?]}] places
                                       :when                  new?]
                                   label))
        names  (merge ids labels)
        named  #(get names % %)]
    {:changes (into (vec changes)
                    (comp (map #(rename % names)) (remove (set changes)))
                    loaded)
     :nodes   (merge (into {}
                           (map (fn [[label place]]
                                  [(named label)
                                   (update place :subject named)]))
                           places)
                     nodes)}))

(defn resources
  "The IRIs in the pending `changes`, as a set: every subject, property and
  object of their triples that is a keyword, and every resource that they
  unreference."
  [changes]
  (into (unreferenced changes)
        (comp (mapcat (juxt :add :retract)) cat cat (filter keyword?))
        changes))

(defn changed-properties
  "The properties of the subject `s` whose values the pending `changes` add
  or retract, as a set."
  [changes s]
  (into #{}
        (comp (mapcat (juxt :add :retract))
              cat
              (filter #(= s (first %)))
              (map second))
        changes))

(defn moves
  "The values that the pending `changes` move from one property of the
  subject `s` to another, as maps of the :value, the property that it moves
  :from and the one that it moves :to. A move is a change that retracts a
  value under one property and adds the same value under another."
  [changes s]
  (for [{:keys [add retract]} changes
        [s' from v] retract
        [s'' to v'] add
        :when       (and (= s s' s'') (= v v') (not= from to))]
    {:value v :from from :to to}))

(defn property-changes
  "What the pending `changes` do to the values of the property `p` of the
  subject `s`: the values that they have :added and :retracted in all, as
  sets, and the ones :replaced, as a map of a retracted value to the values
  that its change adds."
  [changes s p]
  (let [values (fn [triples]
                 (into #{}
                       (keep (fn [[s' p' o]]
                               (when (and (= s' s) (= p' p))
                                 o)))
                       triples))
        {:keys [add retract]} (net changes)]
    {:added     (values add)
     :retracted (values retract)
     :replaced  (reduce (fn [m {:keys [add retract]}]
                          (if-let [added (not-empty (values add))]
                            (reduce #(update %1 %2 (fnil into []) added)
                                    m
                                    (values retract))
                            m))
                        {}
                        changes)}))
