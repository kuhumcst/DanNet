(ns dk.cst.dannet.db.shapes-test
  "Fixture-based tests for the SHACL shapes. These are self-contained: they
  validate small in-memory graphs and do not require a running database.

  Every property shape in shapes/base.ttl has a negative fixture below, asserted on
  the stable [:source-shape :constraint-component] identity of the resulting
  violation, except the sh:sparql constraints, which are identified by
  :message or :focus-node instead (see the `hypernym-shapes` deftest)."
  (:require [clojure.test :refer [deftest is testing]]
            [dk.cst.theophrastus :as theo]
            [dk.cst.theophrastus.shacl :as shacl]
            [dk.cst.theophrastus.term :refer [->LangString lang]]
            [dk.cst.dannet.bad-files :as bad]
            [dk.cst.dannet.change :as change]
            [dk.cst.dannet.db.shapes :as shapes]
            [dk.cst.dannet.editable :as editable]
            [dk.cst.dannet.entry :as entry]
            [dk.cst.dannet.prefix :as prefix]
            [dk.cst.dannet.test-util :as util])
  (:import [org.apache.jena.rdf.model ModelFactory]))

(def ^:private prefixes "
@prefix rdf:     <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
@prefix ontolex: <http://www.w3.org/ns/lemon/ontolex#> .
@prefix owl:     <http://www.w3.org/2002/07/owl#> .
@prefix rdfs:    <http://www.w3.org/2000/01/rdf-schema#> .
@prefix skos:    <http://www.w3.org/2004/02/skos/core#> .
@prefix wn:      <https://globalwordnet.github.io/schemas/wn#> .
@prefix dn:      <https://wordnet.dk/dannet/data/> .
@prefix dns:     <https://wordnet.dk/dannet/schema/> .
@prefix dnt:     <https://wordnet.dk/dannet/types/> .
@prefix dnc:     <https://wordnet.dk/dannet/concepts/> .
@prefix ili:     <http://globalwordnet.org/ili/> .
")

(defn- validate-ttl
  [ttl]
  (shapes/validate (util/ttl->db (str prefixes ttl))))

(defn- shape+constraint
  "The set of [shape constraint] pairs among the violations for `ttl`."
  [ttl]
  (->> (validate-ttl ttl)
       :results
       (map (juxt :source-shape :constraint-component))
       set))

(deftest conforming-fixtures
  (testing "well-formed entry + sense + synset conforms"
    (is (:conforms? (validate-ttl "
dn:entry-1 a ontolex:LexicalEntry ;
  rdfs:label \"hund\" ; wn:partOfSpeech wn:noun ;
  ontolex:sense dn:sense-1 ; ontolex:canonicalForm dn:form-1 ;
  skos:inScheme <https://wordnet.dk/dannet/data> .
dn:form-1 ontolex:writtenRep \"hund\"@da .
dn:sense-1 a ontolex:LexicalSense ; rdfs:label \"hund\" ;
  skos:inScheme <https://wordnet.dk/dannet/data> .
dn:synset-1 a ontolex:LexicalConcept ; rdfs:label \"{hund}\" ;
  skos:inScheme <https://wordnet.dk/dannet/data> .")))))

(deftest lexical-entry-shape
  (testing "missing rdfs:label"
    (is (contains? (shape+constraint "
dn:e a ontolex:LexicalEntry ; wn:partOfSpeech wn:noun ;
  ontolex:sense dn:s ; ontolex:canonicalForm dn:f .")
                   [:dns/LexicalEntryShape-label
                    :sh/MinCountConstraintComponent])))
  (testing "missing wn:partOfSpeech"
    (is (contains? (shape+constraint "
dn:e a ontolex:LexicalEntry ; rdfs:label \"hund\" ;
  ontolex:sense dn:s ; ontolex:canonicalForm dn:f .")
                   [:dns/LexicalEntryShape-partOfSpeech
                    :sh/MinCountConstraintComponent])))
  (testing "missing ontolex:sense"
    (is (contains? (shape+constraint "
dn:e a ontolex:LexicalEntry ; rdfs:label \"hund\" ;
  wn:partOfSpeech wn:noun ; ontolex:canonicalForm dn:f .")
                   [:dns/LexicalEntryShape-sense
                    :sh/MinCountConstraintComponent])))
  (testing "missing ontolex:canonicalForm"
    (is (contains? (shape+constraint "
dn:e a ontolex:LexicalEntry ; rdfs:label \"hund\" ;
  wn:partOfSpeech wn:noun ; ontolex:sense dn:s .")
                   [:dns/LexicalEntryShape-canonicalForm
                    :sh/MinCountConstraintComponent])))
  (testing "two canonical forms"
    (is (contains? (shape+constraint "
dn:e a ontolex:LexicalEntry ; rdfs:label \"hund\" ;
  wn:partOfSpeech wn:noun ; ontolex:sense dn:s ;
  ontolex:canonicalForm dn:f1 , dn:f2 .")
                   [:dns/LexicalEntryShape-canonicalForm
                    :sh/MaxCountConstraintComponent])))
  (testing "canonical form must not be a literal"
    (is (contains? (shape+constraint "
dn:e a ontolex:LexicalEntry ; rdfs:label \"hund\" ;
  wn:partOfSpeech wn:noun ; ontolex:sense dn:s ;
  ontolex:canonicalForm \"hund\" .")
                   [:dns/LexicalEntryShape-canonicalForm
                    :sh/NodeKindConstraintComponent])))
  (testing "canonical form without a written representation (issue #203)"
    (is (contains? (shape+constraint "
dn:e a ontolex:LexicalEntry ; rdfs:label \"hund\" ;
  wn:partOfSpeech wn:noun ; ontolex:sense dn:s ;
  ontolex:canonicalForm dn:f .")
                   [:dns/LexicalEntryShape-writtenRep
                    :sh/MinCountConstraintComponent]))))

(deftest lexical-sense-shape
  (testing "missing rdfs:label, flagged with its focus node"
    (let [{:keys [conforms? results]} (validate-ttl "
dn:sense-2 a ontolex:LexicalSense .")]
      (is (false? conforms?))
      (is (some #(= :dn/sense-2 (:focus-node %)) results))
      (is (contains? (set (map (juxt :source-shape :constraint-component)
                               results))
                     [:dns/LexicalSenseShape-label
                      :sh/MinCountConstraintComponent])))))

(deftest lexical-concept-shape
  (testing "missing rdfs:label"
    (is (contains? (shape+constraint "
dn:synset-2 a ontolex:LexicalConcept .")
                   [:dns/LexicalConceptShape-label
                    :sh/MinCountConstraintComponent])))
  (testing "two ontological types"
    (is (contains? (shape+constraint "
dn:synset-2 a ontolex:LexicalConcept ; rdfs:label \"{a}\" ;
  dns:ontologicalType dnt:Animal , dnt:Object .")
                   [:dns/LexicalConceptShape-ontologicalType
                    :sh/MaxCountConstraintComponent]))))

(deftest hypernym-shapes
  ;; SPARQL constraints all report :sh/SPARQLConstraintComponent and Jena's
  ;; ReportEntry#sourceConstraint holds the shape, so the individual
  ;; constraint is identified by :severity + :message instead. Jena only
  ;; parses one message on a SPARQL constraint, so the set holds one.
  (let [entry-info (fn [ttl]
                     (->> (validate-ttl ttl) :results
                          (map (juxt :source-shape :severity
                                     (comp first :message)))
                          set))]
    (testing "self-hypernymy is a violation"
      (is (contains? (entry-info "
dn:synset-2 a ontolex:LexicalConcept ; rdfs:label \"{a}\" ;
  wn:hypernym dn:synset-2 .")
                     [:dns/HypernymHierarchyShape :sh/Violation
                      "A synset must not be its own hypernym."])))
    (testing "mutual hypernymy is a violation"
      (is (contains? (entry-info "
dn:synset-2 a ontolex:LexicalConcept ; rdfs:label \"{a}\" ;
  wn:hypernym dn:synset-3 .
dn:synset-3 a ontolex:LexicalConcept ; rdfs:label \"{b}\" ;
  wn:hypernym dn:synset-2 .")
                     [:dns/HypernymHierarchyShape :sh/Violation
                      "Two synsets must not be hypernyms of each other."])))
    (testing "cross-POS hypernymy is only a warning"
      (let [ttl "
dn:synset-2 a ontolex:LexicalConcept ; rdfs:label \"{a}\" ;
  ontolex:lexicalizedSense dn:sense-2 ; wn:hypernym dn:synset-3 .
dn:synset-3 a ontolex:LexicalConcept ; rdfs:label \"{b}\" ;
  ontolex:lexicalizedSense dn:sense-3 .
dn:sense-2 a ontolex:LexicalSense ; rdfs:label \"a\" .
dn:sense-3 a ontolex:LexicalSense ; rdfs:label \"b\" .
dn:word-2 a ontolex:Word ; rdfs:label \"a\" ; wn:partOfSpeech wn:noun ;
  ontolex:sense dn:sense-2 ; ontolex:canonicalForm dn:form-2 .
dn:word-3 a ontolex:Word ; rdfs:label \"b\" ; wn:partOfSpeech wn:verb ;
  ontolex:sense dn:sense-3 ; ontolex:canonicalForm dn:form-3 .
dn:form-2 ontolex:writtenRep \"a\"@da .
dn:form-3 ontolex:writtenRep \"b\"@da ."
            result (validate-ttl ttl)]
        (is (contains? (->> (:results result)
                            (map (juxt :source-shape :severity :focus-node)) set)
                       [:dns/HypernymPOSShape :sh/Warning :dn/synset-2]))
        ;; Warnings never block, cf. the write-gating/baseline semantics.
        (is (not (shacl/violations? result)))))
    (testing "hierarchy with agreeing POS produces no hypernym entries"
      (is (empty? (filter (comp #{:dns/HypernymHierarchyShape
                                  :dns/HypernymPOSShape} :source-shape)
                          (:results (validate-ttl "
dn:synset-2 a ontolex:LexicalConcept ; rdfs:label \"{a}\" ;
  wn:hypernym dn:synset-3 .
dn:synset-3 a ontolex:LexicalConcept ; rdfs:label \"{b}\" ."))))))))

(deftest ili-relation-shape
  ;; SPARQL constraint, so identified by :severity and :focus-node rather than
  ;; :constraint-component.
  (testing "eq* relation targeting an ILI entry is a violation (issue #205)"
    (is (contains? (->> (validate-ttl "
dn:synset-2 a ontolex:LexicalConcept ; rdfs:label \"{a}\" ;
  dns:eqHyponym ili:i48720 .")
                        :results
                        (map (juxt :source-shape :severity :focus-node))
                        set)
                   [:dns/IliRelationShape :sh/Violation :dn/synset-2])))
  (testing "wn:ili and eq* to a synset produce no ILI entries"
    (is (empty? (filter (comp #{:dns/IliRelationShape} :source-shape)
                        (:results (validate-ttl "
dn:synset-2 a ontolex:LexicalConcept ; rdfs:label \"{a}\" ;
  wn:ili ili:i48720 ;
  dns:eqHyponym <https://en-word.net/id/oewn-02486953-n> .")))))))

(deftest negation-contradiction-shape
  ;; SPARQL constraint, so identified by :severity and :focus-node rather than
  ;; :constraint-component.
  (let [negation "
[] a owl:NegativePropertyAssertion ;
  owl:sourceIndividual dn:synset-2 ;
  owl:assertionProperty wn:agent ;
  owl:targetIndividual dn:synset-3 .
dn:synset-2 a ontolex:LexicalConcept ; rdfs:label \"{a}\" .
dn:synset-3 a ontolex:LexicalConcept ; rdfs:label \"{b}\" ."]
    (testing "a relation that a negation denies is a violation"
      (is (contains? (->> (validate-ttl (str negation "
dn:synset-2 wn:agent dn:synset-3 ."))
                          :results
                          (map (juxt :source-shape :severity :focus-node))
                          set)
                     [:dns/NegationContradictionShape :sh/Violation :dn/synset-2])))
    (testing "a negation alone produces no negation entries"
      (is (empty? (filter (comp #{:dns/NegationContradictionShape} :source-shape)
                          (:results (validate-ttl negation))))))))

(deftest ili-shapes
  (let [entries (fn [ttl]
                  (->> (validate-ttl ttl) :results
                       (map (juxt :source-shape :severity :focus-node)) set))]
    (testing "several wn:ili on one synset are a violation"
      (is (contains? (entries "
dn:synset-2 a ontolex:LexicalConcept ; rdfs:label \"{a}\" ;
  wn:ili ili:i1 , ili:i2 .")
                     [:dns/LexicalConceptShape-ili :sh/Violation :dn/synset-2])))
    (testing "a wn:eq_synonym target without the synset's wn:ili is a warning"
      (is (contains? (entries "
dn:synset-2 a ontolex:LexicalConcept ; rdfs:label \"{a}\" ;
  wn:ili ili:i1 ; wn:eq_synonym <https://en-word.net/id/oewn-2-n> .
<https://en-word.net/id/oewn-2-n> wn:ili ili:i2 .")
                     [:dns/IliEqSynonymShape :sh/Warning :dn/synset-2])))
    (testing "agreeing wn:ili and wn:eq_synonym produce no ILI entries"
      (is (empty? (filter (comp #{:dns/LexicalConceptShape-ili
                                  :dns/IliEqSynonymShape} first)
                          (entries "
dn:synset-2 a ontolex:LexicalConcept ; rdfs:label \"{a}\" ;
  wn:ili ili:i1 ; wn:eq_synonym <https://en-word.net/id/oewn-1-n> .
<https://en-word.net/id/oewn-1-n> wn:ili ili:i1 .")))))))

(deftest eq-relation-shape
  (testing "two eq* relations to the same synset are a violation"
    (let [result (validate-ttl "
dn:synset-2 a ontolex:LexicalConcept ; rdfs:label \"{a}\" ;
  wn:eq_synonym <https://en-word.net/id/oewn-02486953-n> ;
  dns:eqSimilar <https://en-word.net/id/oewn-02486953-n> .")]
      (is (contains? (->> (:results result)
                          (map (juxt :source-shape :severity :focus-node)) set)
                     [:dns/EqRelationShape :sh/Violation :dn/synset-2]))
      (is (shacl/violations? result))))
  (testing "eq* relations to different synsets produce no eq* entries"
    (is (empty? (filter (comp #{:dns/EqRelationShape} :source-shape)
                        (:results (validate-ttl "
dn:synset-2 a ontolex:LexicalConcept ; rdfs:label \"{a}\" ;
  wn:eq_synonym <https://en-word.net/id/oewn-02486953-n> ;
  dns:eqHypernym <https://en-word.net/id/oewn-02084071-n> .")))))))

(deftest synset-type-shape
  (testing "a lexicalized synset missing its type is a violation"
    (is (contains? (shape+constraint "
dn:synset-2 rdfs:label \"{a}\" ; ontolex:lexicalizedSense dn:sense-2 .")
                   [:dns/SynsetTypeShape :sh/ClassConstraintComponent])))
  (testing "a typed synset produces no type entries"
    (is (empty? (filter (comp #{:dns/SynsetTypeShape} :source-shape)
                        (:results (validate-ttl "
dn:synset-2 a ontolex:LexicalConcept ; rdfs:label \"{a}\" ;
  ontolex:lexicalizedSense dn:sense-2 .")))))))

(deftest validate-node-targeting
  (testing "targeted validation only checks the given focus node"
    (let [g (util/ttl->db (str prefixes "
dn:entry-1 a ontolex:LexicalEntry ;
  rdfs:label \"hund\" ; wn:partOfSpeech wn:noun ;
  ontolex:sense dn:sense-1 ; ontolex:canonicalForm dn:form-1 ;
  skos:inScheme <https://wordnet.dk/dannet/data> .
dn:form-1 ontolex:writtenRep \"hund\"@da .
dn:sense-2 a ontolex:LexicalSense ;
  skos:inScheme <https://wordnet.dk/dannet/data> ."))]
      ;; the graph as a whole has a violation...
      (is (false? (:conforms? (shapes/validate g))))
      ;; ...but the well-formed entry validates clean in isolation
      (is (:conforms? (shapes/validate-node g :dn/entry-1)))
      ;; ...while the bad sense is still flagged when targeted directly
      (is (= [[:dns/LexicalSenseShape-label :sh/MinCountConstraintComponent]]
             (map (juxt :source-shape :constraint-component)
                  (:results (shapes/validate-node g :dn/sense-2))))))))

(deftest validate-changes-gate
  (let [g            (util/ttl->dataset (str prefixes "
dn:entry-1 a ontolex:LexicalEntry ;
  rdfs:label \"hund\" ; wn:partOfSpeech wn:noun ;
  ontolex:sense dn:sense-1 ; ontolex:canonicalForm dn:form-1 ;
  skos:inScheme <https://wordnet.dk/dannet/data> .
dn:form-1 ontolex:writtenRep \"hund\"@da .
dn:entry-2 a ontolex:LexicalEntry ;
  rdfs:label \"kat\" ; wn:partOfSpeech wn:noun ;
  ontolex:sense dn:sense-3 ;
  ontolex:canonicalForm [ ontolex:writtenRep \"kat\"@da ] ;
  skos:inScheme <https://wordnet.dk/dannet/data> ."))
        dn           (theo/named-graph g prefix/dn-graph)
        before       (set (theo/triples dn))
        kat          #rdf/langstring ["kat" "da"]
        replace-form (fn [old new]
                       {:where   [[:dn/entry-2 :ontolex/canonicalForm '?f]]
                        :retract #{['?f :ontolex/writtenRep old]}
                        :add     #{['?f :ontolex/writtenRep new]}})]
    (testing "a deadline that has passed stops the validation"
      (let [changes [{:retract #{[:dn/entry-1 :rdfs/label "hund"]}}]]
        (is (thrown? java.util.concurrent.TimeoutException
                     (shapes/validate-changes g [] changes 0)))
        (is (shapes/validate-changes
              g [] changes (+ (System/currentTimeMillis) 60000))
            "and one that is ahead doesn't")))
    (testing "retracting a required triple blocks the write"
      (let [result (shapes/validate-changes
                     g [{:retract #{[:dn/entry-1 :rdfs/label "hund"]}}])]
        (is (shacl/violations? result))
        (is (= [[:dn/entry-1 :dns/LexicalEntryShape-label]]
               (map (juxt :focus-node :source-shape) (:results result))))))
    (testing "a blank node is checked through the resource it hangs off"
      (let [result (shapes/validate-changes
                     g [{:where   [[:dn/entry-2 :ontolex/canonicalForm '?f]]
                         :retract #{['?f :ontolex/writtenRep kat]}}])]
        (is (= [[:dn/entry-2 :dns/LexicalEntryShape-writtenRep]]
               (map (juxt :focus-node :source-shape) (:results result)))))
      (is (:conforms? (shapes/validate-changes
                        g [(replace-form kat #rdf/langstring ["katte" "da"])]))))
    (testing "a stale change fails rather than validating something else"
      (is (thrown? clojure.lang.ExceptionInfo
                   (shapes/validate-changes
                     g [(replace-form #rdf/langstring ["hund" "da"] kat)])))
      (is (thrown? clojure.lang.ExceptionInfo
                   (shapes/validate-changes
                     g [{:retract #{[:dn/entry-1 :rdfs/label "kat"]}}]))
          "a retracted triple must exist"))
    (testing "the changes are made in order"
      (is (:conforms? (shapes/validate-changes
                        g [(replace-form kat #rdf/langstring ["katte" "da"])
                           (replace-form #rdf/langstring ["katte" "da"]
                                         #rdf/langstring ["katten" "da"])])))
      (is (thrown? clojure.lang.ExceptionInfo
                   (shapes/validate-changes
                     g [(replace-form kat #rdf/langstring ["katte" "da"])
                        (replace-form kat #rdf/langstring ["katten" "da"])]))
          "the second one is stale"))
    (testing "a base is made first and isn't validated"
      (let [katte   #rdf/langstring ["katte" "da"]
            onwards (replace-form katte #rdf/langstring ["katten" "da"])]
        (is (thrown? clojure.lang.ExceptionInfo
                     (shapes/validate-changes g [onwards]))
            "a change that is stale on the data")
        (is (:conforms? (shapes/validate-changes
                          g [(replace-form kat katte)] [onwards]))
            "fits on top of the base")
        (is (:conforms? (shapes/validate-changes
                          g
                          [{:retract #{[:dn/entry-1 :rdfs/label "hund"]}}]
                          [{:add #{[:dn/entry-1 :ontolex/sense :dn/sense-2]}}]))
            "a rule that the base breaks isn't held against the changes")
        (is (= onwards
               (try
                 (shapes/validate-changes g [onwards] [])
                 (catch clojure.lang.ExceptionInfo e
                   (:change (ex-data e)))))
            "a change of the base that can't be made is named too")))
    (testing "a conforming edit passes and the base graph is never mutated"
      (is (:conforms? (shapes/validate-changes
                        g [{:add #{[:dn/entry-1 :ontolex/sense :dn/sense-2]}}])))
      (is (:conforms? (shapes/validate-changes g [])))
      (is (= before (set (theo/triples dn))))))
  (testing "what is thrown says why a change can't be made, and names it"
    (let [g (util/ttl->dataset (str prefixes "dn:entry-1 rdfs:label \"hund\" ."))
          stale {:retract #{[:dn/entry-1 :rdfs/label "kat"]}}
          e     (try
                  (shapes/validate-changes g [stale])
                  (catch clojure.lang.ExceptionInfo e
                    e))]
      (is (re-find #"doesn't have what this change removes" (ex-message e)))
      (is (= stale (:change (ex-data e))))))
  (testing "a change only reaches the dn: graph"
    (let [g (util/ttl->dataset (str prefixes "dn:entry-1 rdfs:label \"hund\" ."))]
      (theo/transact! (theo/named-graph g "<https://example.com/other>")
                      [[:dn/entry-1 :rdfs/comment "x"]])
      (is (thrown? clojure.lang.ExceptionInfo
                   (shapes/validate-changes
                     g [{:retract #{[:dn/entry-1 :rdfs/comment "x"]}}])))))
  (testing "an old problem doesn't count against a change"
    (let [g         (util/ttl->dataset (str prefixes "
dn:entry-1 a ontolex:LexicalEntry ;
  wn:partOfSpeech wn:noun ;
  ontolex:sense dn:sense-1 ; ontolex:canonicalForm dn:form-1 ;
  skos:inScheme <https://wordnet.dk/dannet/data> .
dn:form-1 ontolex:writtenRep \"hund\"@da ."))
          shapes-of #(map :source-shape (:results (shapes/validate-changes g %)))]
      (is (empty? (shapes-of [{:add #{[:dn/entry-1 :ontolex/sense :dn/sense-2]}}]))
          "the entry had no label before the change either")
      (is (= [:dns/LexicalEntryShape-partOfSpeech]
             (shapes-of [{:retract #{[:dn/entry-1 :wn/partOfSpeech :wn/noun]}}]))
          "only the problem that the change brings"))))

(deftest editorial-rules
  ;; One well-formed entry + sense + synset, incl. an ontological type, a
  ;; lexicographer file and a hypernym; each testing block below then submits
  ;; one offending edit.
  (let [g (util/ttl->dataset (str prefixes "
dn:synset-1 a ontolex:LexicalConcept ; rdfs:label \"{hund}\"@da ;
  skos:definition \"et dyr\"@da ;
  ontolex:lexicalizedSense dn:sense-1 ;
  dns:ontologicalType dnt:Animal ;
  wn:lexfile \"noun.animal\" ;
  wn:hypernym dn:synset-2 ;
  skos:inScheme <https://wordnet.dk/dannet/data> .
dn:synset-2 a ontolex:LexicalConcept ; rdfs:label \"{dyr}\"@da .
dnt:Animal a dns:OntologicalType ; rdf:_1 dnc:Animal .
dn:sense-1 a ontolex:LexicalSense ; rdfs:label \"hund_§1\"@da ;
  skos:inScheme <https://wordnet.dk/dannet/data> .
dn:word-1 a ontolex:Word ; rdfs:label \"\\\"hund\\\"\"@da ;
  wn:partOfSpeech wn:noun ; ontolex:sense dn:sense-1 ;
  ontolex:canonicalForm dn:form-1 ;
  skos:inScheme <https://wordnet.dk/dannet/data> .
dn:form-1 ontolex:writtenRep \"hund\"@da .
dn:word-3 a ontolex:Word ; rdfs:label \"\\\"kat\\\"\"@da ;
  wn:partOfSpeech wn:noun ; ontolex:sense dn:sense-1 ;
  ontolex:canonicalForm [ ontolex:writtenRep \"kat\"@da ] ;
  skos:inScheme <https://wordnet.dk/dannet/data> .
<https://en-word.net/id/oewn-1-n> a ontolex:LexicalConcept ."))
        entry-set (fn [triples]
                    (->> (shapes/validate-changes g [{:add triples}]) :results
                         (map (juxt :focus-node :source-shape :severity)) set))
        shapes-of (fn [change]
                    (->> (shapes/validate-changes g [change]) :results
                         (map (juxt :source-shape :severity)) set))]
    (testing "a well-formed synset edit produces no entries"
      (is (:conforms? (shapes/validate-changes
                        g [{:add #{[:dn/synset-1 :wn/hypernym :dn/synset-2]}}]))))
    (testing "an unwrapped word label blocks"
      (is (contains? (entry-set #{[:dn/word-2 :rdf/type :ontolex/Word]
                                  [:dn/word-2 :rdfs/label (->LangString "kat" "da")]})
                     [:dn/word-2 :dns/EditorialWordShape-label :sh/Violation])))
    (testing "a part of speech outside the policy set blocks"
      (is (contains? (entry-set #{[:dn/word-2 :rdf/type :ontolex/Word]
                                  [:dn/word-2 :wn/partOfSpeech :wn/adverb]})
                     [:dn/word-2 :dns/EditorialWordShape-partOfSpeech :sh/Violation])))
    (testing "a dangling hypernym target blocks"
      (is (contains? (entry-set #{[:dn/synset-1 :wn/hypernym :dn/synset-404]})
                     [:dn/synset-1 :dns/EditorialConceptShape-hypernymValue
                      :sh/Violation])))
    (testing "a dangling English link blocks"
      (is (contains? (entry-set #{[:dn/synset-1 :wn/eq_synonym :en/oewn-404-n]})
                     [:dn/synset-1 :dns/EditorialConceptShape-eq_synonym
                      :sh/Violation]))
      (is (empty? (entry-set #{[:dn/synset-1 :wn/eq_synonym :en/oewn-1-n]}))
          "a link to a typed synset doesn't"))
    (testing "a relation links synsets of the right dataset"
      (is (empty? (entry-set #{[:dn/synset-1 :wn/mero_part :dn/synset-2]})))
      (is (contains? (entry-set #{[:dn/synset-1 :wn/mero_part :en/oewn-1-n]})
                     [:dn/synset-1 :dns/EditorialConceptShape-mero_part
                      :sh/Violation])
          "an English synset isn't a part of a Danish one")
      (is (contains? (entry-set #{[:dn/synset-1 :dns/eqHypernym :dn/synset-2]})
                     [:dn/synset-1 :dns/EditorialConceptShape-eqHypernym
                      :sh/Violation])
          "and an English link doesn't go to a Danish synset")
      (is (contains? (entry-set #{[:dn/synset-1 :wn/agent :dn/sense-1]})
                     [:dn/synset-1 :dns/EditorialConceptShape-agent
                      :sh/Violation])
          "a sense isn't a synset"))
    (testing "a mark is one of the values in use"
      (is (empty? (entry-set #{[:dn/synset-1 :dns/gender :dns/Female]})))
      (is (contains? (entry-set #{[:dn/synset-1 :dns/gender :dn/synset-2]})
                     [:dn/synset-1 :dns/EditorialConceptShape-gender
                      :sh/Violation]))
      (is (contains? (entry-set #{[:dn/sense-1 :lexinfo/register :lexinfo/old]})
                     [:dn/sense-1 :dns/EditorialSenseShape-register
                      :sh/Violation]))
      (is (empty? (entry-set #{[:dn/sense-1 :lexinfo/dating :lexinfo/old]}))))
    (testing "a synset has at most one sentiment, positive or negative"
      (let [sentiment (fn [label polarity]
                        #{[:dn/synset-1 :dns/sentiment label]
                          [label :marl/hasPolarity polarity]})
            shape     [:dn/synset-1 :dns/EditorialConceptShape-sentiment
                       :sh/Violation]]
        (is (empty? (entry-set (sentiment '_s :marl/Negative))))
        (is (= #{shape} (entry-set (sentiment '_s :marl/Neutral)))
            "a polarity that dn: doesn't use blocks")
        (is (= #{shape} (entry-set #{[:dn/synset-1 :dns/sentiment '_s]}))
            "and so does a sentiment without a polarity")
        (is (= #{shape} (entry-set (into (sentiment '_s :marl/Negative)
                                         (sentiment '_t :marl/Positive))))
            "or a second sentiment")))
    (testing "a non-dnc member in a new ontological type blocks"
      (is (contains? (entry-set #{[:dnt/Fish-Object :rdf/type :dns/OntologicalType]
                                  [:dnt/Fish-Object :rdf/_1 :dnc/Object]
                                  [:dnt/Fish-Object :rdf/_2 :dn/synset-1]})
                     [:dnt/Fish-Object :dns/EditorialOntotypeShape :sh/Violation])))
    (testing "the lemma of a new word fits the class of the word"
      (let [results (fn [class lemma]
                      (entry-set #{[:dn/word-2 :rdf/type class]
                                   [:dn/word-2 :ontolex/canonicalForm '_form]
                                   ['_form :ontolex/writtenRep
                                    (->LangString lemma "da")]}))
            blocked (fn [shape]
                      [:dn/word-2 shape :sh/Violation])
            word    (blocked :dns/EditorialWordLemmaShape-writtenRep)
            mwe     (blocked :dns/EditorialMultiwordLemmaShape-writtenRep)
            affix   (blocked :dns/EditorialAffixLemmaShape-writtenRep)]
        (is (not (contains? (results :ontolex/Word "kat") word)))
        (is (contains? (results :ontolex/Word "i dag") word)
            "a lemma with a space isn't a word")
        (is (contains? (results :ontolex/Word "-agtig") word)
            "and neither is one with a hyphen at an end")
        (is (not (contains? (results :ontolex/MultiwordExpression "i dag")
                            mwe)))
        (is (contains? (results :ontolex/MultiwordExpression "kat") mwe))
        (is (contains? (results :ontolex/MultiwordExpression "Vig ") mwe)
            "a stray space doesn't make a multiword expression")
        (is (not (contains? (results :ontolex/Affix "-agtig") affix)))
        (is (not (contains? (results :ontolex/Affix "u-") affix)))
        (is (contains? (results :ontolex/Affix "kat") affix))))
    (testing "a brace-wrapped sense label blocks"
      (is (contains? (entry-set #{[:dn/sense-2 :rdf/type :ontolex/LexicalSense]
                                  [:dn/sense-2 :rdfs/label (->LangString "{fisk_§1}" "da")]})
                     [:dn/sense-2 :dns/EditorialSenseShape-label :sh/Violation])))
    (testing "a minimal new synset only warns (definition, ontotype, hypernym, lexfile)"
      (let [result (shapes/validate-changes
                     g [{:add #{[:dn/synset-3 :rdf/type :ontolex/LexicalConcept]
                                [:dn/synset-3 :rdfs/label (->LangString "{kat}" "da")]
                                [:dn/synset-3 :ontolex/lexicalizedSense :dn/sense-3]
                                [:dn/sense-3 :rdf/type :ontolex/LexicalSense]
                                [:dn/sense-3 :rdfs/label (->LangString "kat_§1" "da")]
                                [:dn/word-3 :ontolex/sense :dn/sense-3]
                                [:dn/synset-3 :skos/inScheme
                                 "<https://wordnet.dk/dannet/data>"]}}])]
        (is (not (shacl/violations? result)))
        (is (= #{:dns/EditorialConceptShape-definition
                 :dns/EditorialConceptShape-ontologicalType
                 :dns/EditorialConceptShape-hypernym
                 :dns/EditorialConceptShape-lexfile}
               (set (map :source-shape (:results result)))))))
    (testing "a lexicographer file starts with a part of speech"
      (is (contains? (entry-set #{[:dn/synset-1 :wn/lexfile "animal"]})
                     [:dn/synset-1 :dns/EditorialConceptShape-lexfileValue
                      :sh/Violation]))
      (is (empty? (entry-set #{[:dn/synset-1 :wn/lexfile "noun.Tops"]}))))
    (testing "a synset that loses its lexicographer file only warns"
      (is (= #{[:dns/EditorialConceptShape-lexfile :sh/Warning]}
             (shapes-of {:retract #{[:dn/synset-1 :wn/lexfile "noun.animal"]}}))))
    (testing "a DSL sense ID is digits"
      (is (contains? (entry-set #{[:dn/sense-1 :dns/dslSense "1.a"]})
                     [:dn/sense-1 :dns/EditorialSenseShape-dslSense
                      :sh/Violation]))
      (is (empty? (entry-set #{[:dn/sense-1 :dns/dslSense "21054863"]}))))
    (testing "an edited entry follows the base shape of its kind"
      (is (= #{[:dns/LexicalEntryShape-partOfSpeech :sh/Violation]}
             (shapes-of {:retract #{[:dn/word-1 :wn/partOfSpeech :wn/noun]}}))
          "and only the base shape reports a broken base rule")
      (is (empty? (shapes-of {:retract #{[:dn/synset-1 :skos/inScheme
                                          "<https://wordnet.dk/dannet/data>"]}}))
          "a value that the build writes is back before the rules are checked"))
    (testing "a new entry isn't blamed for lacking what the build writes"
      (let [entry (fn [label]
                    #{[:dn/new-synset-1 :rdf/type :ontolex/LexicalConcept]
                      [:dn/new-synset-1 :ontolex/lexicalizedSense :dn/new-sense-1]
                      [:dn/new-sense-1 :rdf/type :ontolex/LexicalSense]
                      [:dn/new-sense-1 :rdfs/label (->LangString label "da")]
                      [:dn/word-1 :ontolex/sense :dn/new-sense-1]})]
        (is (= #{[:dn/new-synset-1 :dns/EditorialConceptShape-definition :sh/Warning]
                 [:dn/new-synset-1 :dns/EditorialConceptShape-ontologicalType :sh/Warning]
                 [:dn/new-synset-1 :dns/EditorialConceptShape-hypernym :sh/Warning]
                 [:dn/new-synset-1 :dns/EditorialConceptShape-lexfile :sh/Warning]}
               (entry-set (entry "vovse_§1")))
            "the synset has a label and each resource has its scheme")
        (is (contains? (entry-set (entry "{vovse}"))
                       [:dn/new-sense-1 :dns/EditorialSenseShape-label :sh/Violation])
            "what the entry has itself is still checked")))
    (testing "a sense is the link between one word and one synset"
      (let [sense  #{[:dn/new-sense-1 :rdf/type :ontolex/LexicalSense]
                     [:dn/new-sense-1 :rdfs/label (->LangString "vovse" "da")]}
            word   [:dn/word-1 :ontolex/sense :dn/new-sense-1]
            synset [:dn/synset-1 :ontolex/lexicalizedSense :dn/new-sense-1]
            shape  (fn [end]
                     [:dn/new-sense-1
                      (keyword "dns" (str "EditorialSenseShape-" end))
                      :sh/Violation])]
        (is (empty? (entry-set (conj sense word synset))))
        (is (= #{(shape "word")} (entry-set (conj sense synset))))
        (is (= #{(shape "synset")} (entry-set (conj sense word))))
        (is (= #{(shape "synset")}
               (entry-set (conj sense word synset
                                [:dn/synset-2 :ontolex/lexicalizedSense
                                 :dn/new-sense-1])))
            "not of two synsets")))
    (testing "a sense that a synset no longer points to is checked too"
      (is (contains? (shapes-of {:retract #{[:dn/synset-1
                                             :ontolex/lexicalizedSense
                                             :dn/sense-1]}})
                     [:dns/EditorialSenseShape-synset :sh/Violation])
          "the rule is on the sense, which the change only points to"))
    (testing "the templates of the editor make entries that the rules allow"
      (let [templates (:entries editable/rules)
            sense     (:ontolex/LexicalSense templates)
            word      {:rdfs/label (->LangString "\"vovse\"" "da")}
            made      (fn [class text]
                        (entry/new-entry (get templates class) [] text
                                         '[_new1]))
            flows     {:found
                       (entry/fill sense []
                                   (merge (entry/starting sense {'?word word})
                                          '{?word :dn/word-1
                                            ?synset :dn/synset-2}))
                       :new-synset
                       (entry/fill-around
                         sense [] '?synset (made :ontolex/LexicalConcept nil)
                         {'?word :dn/word-1} {'?word word})
                       :new-word
                       (entry/fill-around
                         sense [] '?word (made :ontolex/Word "vovse")
                         {'?synset :dn/synset-2} {})
                       :new-multiword
                       (entry/fill-around
                         sense [] '?word
                         (made :ontolex/MultiwordExpression "vov vov")
                         {'?synset :dn/synset-2} {})
                       :new-affix
                       (entry/fill-around
                         sense [] '?word (made :ontolex/Affix "vov-")
                         {'?synset :dn/synset-2} {})}
            blocking  (fn [change]
                        (->> (entry-set (:add change))
                             (filter (comp #{:sh/Violation} peek))
                             (map second)
                             (set)))]
        (doseq [[flow change] flows]
          (is (empty? (change/problems change)) (str flow)))
        (is (empty? (blocking (:found flows))))
        (is (empty? (blocking (:new-synset flows)))
            "a new synset only lacks what a synset should have")
        (is (= #{:dns/LexicalEntryShape-partOfSpeech}
               (blocking (:new-word flows)))
            "a new word only lacks its part of speech, which its page asks for")
        (is (= [#{:dns/LexicalEntryShape-partOfSpeech}
                #{:dns/LexicalEntryShape-partOfSpeech}]
               (map (comp blocking flows) [:new-multiword :new-affix]))
            "and so do a new multiword expression and a new affix")))
    (testing "the form of a word is checked through the word"
      (let [written (fn [s lang]
                      ['?f :ontolex/writtenRep (->LangString s lang)])
            change  (fn [m]
                      (assoc m :where [[:dn/word-3 :ontolex/canonicalForm '?f]]))]
        (is (= #{[:dns/EditorialWordShape-canonicalForm :sh/Violation]}
               (shapes-of (change {:retract #{(written "kat" "da")}
                                   :add     #{(written "cat" "en")}})))
            "a written form is in Danish")
        (is (contains? (shapes-of (change {:add #{(written "katte" "da")}}))
                       [:dns/EditorialWordShape-canonicalForm :sh/Violation])
            "and a form has one of them")
        (is (empty? (shapes-of (change {:retract #{(written "kat" "da")}
                                        :add     #{(written "katte" "da")}}))))))
    (testing "a form can be added, with a stressed form that matches it"
      (let [form     (fn [written stressed]
                       {:add (cond-> #{[:dn/word-3 :ontolex/otherForm '_form]
                                       ['_form :ontolex/writtenRep
                                        (->LangString written "da")]}
                               stressed (conj ['_form :dns/stressedRep
                                               (->LangString stressed "da")]))})
            other    [:dns/EditorialWordShape-otherForm :sh/Violation]
            ;; a rule in SPARQL is reported for the shape that has it
            stressed [:dns/EditorialWordShape :sh/Violation]]
        (is (empty? (shapes-of (form "katten" nil))))
        (is (empty? (shapes-of (form "se til" "se ˈtil"))))
        (is (= #{other}
               (shapes-of {:add #{[:dn/word-3 :ontolex/otherForm '_form]}}))
            "a form without a written form blocks")
        (is (= #{other} (shapes-of (form "se til" "se til")))
            "and so does a stressed form without the stress sign")
        (is (= #{stressed} (shapes-of (form "se til" "se ˈtille")))
            "or one that isn't the written form with the sign added")))
    (testing "a form can be removed, but not the canonical one"
      (let [removal (fn [word k]
                      {:where   [[word k '?f]]
                       :retract #{[word k '?f]
                                  ['?f :ontolex/writtenRep
                                   (->LangString "kat" "da")]}})]
        (is (contains? (shapes-of (removal :dn/word-3 :ontolex/canonicalForm))
                       [:dns/LexicalEntryShape-canonicalForm :sh/Violation]))
        (is (:conforms?
              (shapes/validate-changes
                g [{:add #{[:dn/word-1 :ontolex/otherForm '_form]
                           ['_form :ontolex/writtenRep
                            (->LangString "kat" "da")]}}
                   (removal :dn/word-1 :ontolex/otherForm)]))
            "a form that a change made is found by the next one")))
    (testing "re-adding existing triples never breaks maxCount constraints"
      ;; both for an IRI object and for a language-tagged literal
      (is (:conforms? (shapes/validate-changes
                        g [{:add #{[:dn/word-1 :ontolex/canonicalForm :dn/form-1]
                                   [:dn/word-1 :rdfs/label
                                    (->LangString "\"hund\"" "da")]}}]))))))

(deftest lemma-patterns
  (let [model   (ModelFactory/createModelForGraph
                  (.getGraph @shapes/editorial-shapes))
        pattern (fn [shape]
                  (-> (.getResource model (prefix/kw->uri shape))
                      (.getProperty (shapes/sh model "pattern"))
                      (.getObject)
                      (shapes/data)))]
    (doseq [[class shape] {:ontolex/Word
                           :dns/EditorialWordLemmaShape-writtenRep
                           :ontolex/MultiwordExpression
                           :dns/EditorialMultiwordLemmaShape-writtenRep
                           :ontolex/Affix
                           :dns/EditorialAffixLemmaShape-writtenRep}]
      (is (= (str (get-in editable/rules
                          [:entries class :ask '?lemma :pattern]))
             (pattern shape))
          "the shapes have the pattern that the editor asks a new lemma for"))))

(deftest editorial-constraints
  (let [constraints @shapes/editorial-constraints
        synset      (:ontolex/LexicalConcept constraints)
        word        (:ontolex/Word constraints)]
    (is (= {:min 1 :max 1 :in [:wn/noun :wn/verb :wn/adjective]}
           (get-in word [:wn/partOfSpeech :must]))
        "a rule that blocks a write is one that a property must meet")
    (is (= 1 (get-in synset [:wn/ili :must :max]))
        "an entry has the rules of the base shape that its shape names")
    (is (true? (get-in synset [:wn/ili :must :iri?]))
        "a value that has to be an IRI is a resource")
    (let [{:keys [pattern description] :as must}
          (get-in synset [:wn/mero_part :must])]
      (is (= :ontolex/LexicalConcept (:class must))
          "what the shape of a value says of the value counts for the property")
      (is (= "^https://wordnet\\.dk/dannet/data/" pattern))
      (is (= #{"da" "en"} (set (map lang description))))
      (is (= must (get-in synset [:wn/hypernym :must]))
          "and the relations with that shape have the same constraints"))
    (is (not (contains? (:wn/mero_part synset) :node))
        "a value without properties of its own is no nested table")
    (is (= {:min 1 :max 1} (get-in word [:ontolex/canonicalForm :must])))
    (is (= {:min 1 :max 1 :languages ["da"]}
           (get-in word [:ontolex/canonicalForm :node :ontolex/writtenRep
                         :must]))
        "the values of a property can have a shape of their own")
    (is (= (get-in word [:ontolex/canonicalForm :node])
           (get-in word [:ontolex/otherForm :node]))
        "which two properties can share")
    (let [{:keys [pattern max]} (get-in word [:ontolex/otherForm :node
                                              :dns/stressedRep :must])]
      (is (= 1 max))
      (is (re-find (re-pattern pattern) "se ˈtil"))
      (is (not (re-find (re-pattern pattern) "se til"))))
    (is (= {:must {:max 1}
            :node {:marl/hasPolarity
                   {:must {:min 1 :max 1
                           :in  [:marl/Positive :marl/Negative]}}}}
           (:dns/sentiment synset))
        "and the values of a node can be a few to choose between")
    (is (not (contains? synset :skos/inScheme))
        "a rule that no field can use is left out")
    (is (= {:min 1 :max 1 :languages ["da"]}
           (get-in synset [:skos/definition :should]))
        "and one that only warns is one that it should meet")
    (is (= {:must   {:iri? true :class :dns/OntologicalType :max 1}
            :should {:min 1}}
           (:dns/ontologicalType synset))
        "the shapes of one property are taken together")
    (is (= :xsd/string (get-in synset [:wn/lexfile :must :datatype]))
        "a code has a datatype")
    (let [{:keys [pattern description]} (get-in word [:rdfs/label :must])]
      (is (= "^\"[^\"]+\"$" pattern))
      (is (= #{"da" "en"} (set (map lang description)))
          "a pattern comes with a description for an editor in each language"))
    (is (= word (:ontolex/MultiwordExpression constraints))
        "a shape with two target classes holds for both")
    (is (= #{:wn/partOfSpeech :skos/definition}
           (-> (shapes/constraints-of constraints
                                      [:ontolex/LexicalConcept :ontolex/Word])
               (select-keys [:wn/partOfSpeech :skos/definition])
               (keys)
               (set)))
        "a resource of two classes has the constraints of both")))

(deftest validate-export-gate
  (let [->ttl-file (fn [ttl]
                     (doto (java.io.File/createTempFile "shapes-test" ".ttl")
                       (.deleteOnExit)
                       (spit (str prefixes ttl))))]
    (testing "conforming export passes the gate"
      ;; The gate consults :exceeded, not :conforms?, so assert on that.
      (let [result (shapes/validate-export!
                     (.getPath (->ttl-file "
dn:entry-1 a ontolex:LexicalEntry ;
  rdfs:label \"hund\" ; wn:partOfSpeech wn:noun ;
  ontolex:sense dn:sense-1 ; ontolex:canonicalForm dn:form-1 ;
  skos:inScheme <https://wordnet.dk/dannet/data> .
dn:form-1 ontolex:writtenRep \"hund\"@da .
dn:sense-1 a ontolex:LexicalSense ; rdfs:label \"hund\" ;
  skos:inScheme <https://wordnet.dk/dannet/data> .")))]
        (is (empty? (:exceeded result)))
        (is (zero? (:violations result)))
        (is (:conforms? result))))
    (testing "violations exceeding the baseline abort the export"
      ;; A label-less entry violates several LexicalEntryShape constraints
      ;; that have no baseline allowance, so the gate must throw.
      (is (thrown? clojure.lang.ExceptionInfo
                   (shapes/validate-export!
                     (.getPath (->ttl-file "
dn:entry-1 a ontolex:LexicalEntry ."))))))
    (testing "predicates that no schema defines abort the export"
      (is (thrown-with-msg? clojure.lang.ExceptionInfo #"schema definition"
                            (shapes/validate-export!
                              (.getPath (->ttl-file "
dn:entry-1 a ontolex:LexicalEntry ;
  rdfs:label \"hund\" ; wn:partOfSpeech wn:noun ;
  ontolex:sense dn:sense-1 ; ontolex:canonicalForm dn:form-1 ;
  skos:inScheme <https://wordnet.dk/dannet/data> .
dn:form-1 ontolex:writtenRep \"hund\"@da .
dn:sense-1 a ontolex:LexicalSense ; rdfs:label \"hund\" ;
  skos:inScheme <https://wordnet.dk/dannet/data> .
<https://wordnet.dk/dannet/data> dn:build \"1-2\" ."))))))))

(deftest undefined-predicates
  (let [schema (util/ttl->graph (str prefixes "
dns:build rdfs:label \"build\"@en ."))
        data   (util/ttl->graph (str prefixes "
dn:x dn:build \"1-2\" ; dns:build \"1-2\" ;
  <http://rdfs.org/ns/void#triples> 2 ;
  <http://www.w3.org/1999/02/22-rdf-syntax-ns#_1> dn:y ."))]
    (testing "a predicate is undefined unless the schema labels it or it is allowed"
      (is (= ["https://wordnet.dk/dannet/data/build"]
             (shapes/undefined-predicates data schema))))))

(deftest odd-changes
  (let [g (util/ttl->dataset (str prefixes "dn:word-1 rdfs:label \"hund\" ."))]
    ;; a route answers an ExceptionInfo, and anything else is its failure
    (doseq [[what text] bad/odd]
      (is (try
            (map? (shapes/validate-changes
                    g (:changes (change/read-file text))))
            (catch clojure.lang.ExceptionInfo _
              true))
          what))))
