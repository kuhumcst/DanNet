(ns dk.cst.dannet.db.bootstrap-test
  "Tests for the build of a database: its name, and the changes that the
  build of a release makes."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [dk.cst.theophrastus :as theo]
            [dk.cst.dannet.db.bootstrap :as bootstrap]
            [dk.cst.dannet.prefix :as prefix]
            [dk.cst.dannet.release :as release]
            [dk.cst.dannet.test-util :as util])
  (:import [clojure.lang ExceptionInfo]
           [java.io IOException]
           [org.apache.jena.tdb2 TDB2Factory]))

(def entry
  "A word that conforms to the editorial shapes, as Turtle."
  "
@prefix ontolex: <http://www.w3.org/ns/lemon/ontolex#> .
@prefix rdfs:    <http://www.w3.org/2000/01/rdf-schema#> .
@prefix skos:    <http://www.w3.org/2004/02/skos/core#> .
@prefix wn:      <https://globalwordnet.github.io/schemas/wn#> .
@prefix dn:      <https://wordnet.dk/dannet/data/> .
dn:entry-1 a ontolex:LexicalEntry ;
  rdfs:label \"hund\" ; wn:partOfSpeech wn:noun ;
  ontolex:sense dn:sense-1 ; ontolex:canonicalForm dn:form-1 ;
  skos:inScheme <https://wordnet.dk/dannet/data> .
dn:form-1 ontolex:writtenRep \"hund\"@da .")

(def synset
  "A synset of two senses, as Turtle. Its label leaves one of them out, and
  the word of that sense lacks its link to the synset."
  "
@prefix ontolex: <http://www.w3.org/ns/lemon/ontolex#> .
@prefix rdfs:    <http://www.w3.org/2000/01/rdf-schema#> .
@prefix dn:      <https://wordnet.dk/dannet/data/> .
dn:synset-1 a ontolex:LexicalConcept ; rdfs:label \"{køter_§1}\"@da ;
  ontolex:lexicalizedSense dn:sense-1 , dn:sense-2 .
dn:sense-1 rdfs:label \"køter_§1\"@da .
dn:sense-2 rdfs:label \"hund_1§1\"@da .
dn:word-1 ontolex:sense dn:sense-1 ; ontolex:evokes dn:synset-1 .
dn:word-2 ontolex:sense dn:sense-2 .")

(defn datasets
  "A db of an in-memory Dataset and one of TDB2, both with the Turtle `ttl`
  in their dn: graph."
  [ttl]
  (for [db [(theo/db {:prefixes prefix/prefixes})
            (theo/db (TDB2Factory/createDataset) {:prefixes prefix/prefixes})]]
    (do (theo/transact! (theo/named-graph db prefix/dn-graph)
                        (util/ttl->graph ttl))
        db)))

(defn entry-datasets
  "The datasets with the entry in their dn: graph."
  []
  (datasets entry))

(defn senses
  "The senses of the entry in the dn: graph of `dataset`."
  [dataset]
  (set (map last (theo/triples (theo/named-graph dataset prefix/dn-graph)
                               [:dn/entry-1 :ontolex/sense '_]))))

(defn triples
  "Every triple in the dn: graph of `dataset`."
  [dataset]
  (set (theo/triples (theo/named-graph dataset prefix/dn-graph) '[_ _ _])))

(deftest release-changes
  (let [file    "test/change-files/merged-files/fine.edn"
        nowhere "nowhere/merged.edn"
        changes (fn [between-releases? from file]
                  (with-redefs [release/between-releases? between-releases?
                                release/from              from]
                    (bootstrap/release-changes file)))]
    (testing "a build between releases reads no file"
      (is (nil? (changes true "2000-01-01" file)))
      (is (nil? (changes true "2000-01-01" nowhere))))
    (testing "the build of a release reads the file that is set"
      (is (= 2 (count (changes false "2000-01-01" file))))
      (is (= [] (changes false "2000-01-01"
                         "test/change-files/merged-files/none.edn"))
          "also when nothing is merged")
      (is (nil? (changes false "2000-01-01" nil))
          "and has no merged changes when none is set"))
    (testing "the build of a release stops at a file that it can't use"
      (is (thrown? IOException (changes false "2000-01-01" nowhere)))
      (is (thrown-with-msg? ExceptionInfo #"isn't a merged file"
                            (changes false "2000-01-01"
                                     "test/change-files/real-data/fine.edn")))
      (is (thrown-with-msg? ExceptionInfo
                            #"is for the release 2000-01-01, and the build starts from 2000-06-01"
                            (changes false "2000-06-01" file))
          "one for another release among them"))))

(deftest releases
  (let [release (fn [ttl] (bootstrap/release (util/ttl->dataset ttl)))]
    (is (= "2000-01-01" (release "
@prefix owl: <http://www.w3.org/2002/07/owl#> .
<https://wordnet.dk/dannet/data> owl:versionInfo \"2000-01-01\" .")))
    (is (nil? (release "
@prefix dn: <https://wordnet.dk/dannet/data/> .
@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
dn:word-1 rdfs:label \"hund\" ."))
        "a database that names no release")))

(deftest changes-between-releases
  (doseq [dataset (entry-datasets)
          :let [before (triples dataset)]]
    (with-redefs [release/between-releases? true]
      (bootstrap/make-release-changes!
        dataset [{:add #{[:dn/entry-1 :ontolex/sense :dn/sense-2]}}])
      (is (= before (triples dataset))
          "a build between releases changes nothing"))))

(deftest database-names
  (let [files       [(io/file "bootstrap/from/2026-10-02/dannet.zip")]
        label       (fn [s] [{:add #{[:dn/entry-1 :rdfs/label s]}}])
        named       (fn [between-releases? changes]
                      (with-redefs [release/between-releases? between-releases?]
                        (bootstrap/->db-name files changes)))
        between     (partial named true)
        for-release (partial named false)]
    (testing "the build of a release is named after its changes"
      (is (not= (for-release (label "hund")) (for-release (label "kat"))))
      (is (= (for-release (label "hund")) (for-release (label "hund"))))
      (is (distinct? (for-release []) (for-release nil) (between nil))
          "also when there are none, or no file is set"))
    (testing "another version of what a build reads renames the database"
      (doseq [version [#'release/to #'release/oewn-version
                       #'release/premon-version #'release/cor-version
                       #'release/cor-ext-version #'release/cor-sem-version]]
        (is (not= (between nil)
                  (with-redefs-fn {version "another"} #(between nil)))
            (str version))))
    (testing "and so do other files"
      (is (not= (between nil)
                (with-redefs [release/between-releases? true]
                  (bootstrap/->db-name
                    [(io/file "bootstrap/from/2026-12-24/dannet.zip")]
                    nil)))))
    (testing "a build step without a hash stops the naming"
      (let [step  #'bootstrap/add-framenet!
            hash' (:hash (meta step))]
        (try
          (alter-meta! step dissoc :hash)
          (is (thrown-with-msg? ExceptionInfo #"has no hash"
                                (between nil)))
          (finally
            (alter-meta! step assoc :hash hash')))))))

(deftest applying-changes
  (let [add-sense     {:add #{[:dn/entry-1 :ontolex/sense :dn/sense-2]}}
        replace-sense {:retract #{[:dn/entry-1 :ontolex/sense :dn/sense-2]}
                       :add     #{[:dn/entry-1 :ontolex/sense :dn/sense-3]}}
        remove-label  {:retract #{[:dn/entry-1 :rdfs/label "hund"]}}
        stale         {:retract #{[:dn/entry-1 :rdfs/label "kat"]}}
        again         {:add #{[:dn/entry-1 :rdf/type :ontolex/LexicalEntry]}}]
    (doseq [dataset (entry-datasets)]
      (testing "the changes are made in order"
        (bootstrap/apply-changes! dataset [add-sense replace-sense])
        (is (= #{:dn/sense-1 :dn/sense-3} (senses dataset)))))
    (doseq [dataset (entry-datasets)]
      (testing "a change that breaks an editorial rule stops them all"
        (is (thrown-with-msg? ExceptionInfo #"break the editorial rules"
                              (bootstrap/apply-changes!
                                dataset [add-sense remove-label])))
        (is (= #{:dn/sense-1} (senses dataset)))))
    (doseq [dataset (entry-datasets)]
      (testing "a stale change stops them all"
        (is (thrown-with-msg? ExceptionInfo #"doesn't have what this change removes"
                              (bootstrap/apply-changes!
                                dataset [add-sense stale])))
        (is (= #{:dn/sense-1} (senses dataset)))))
    (doseq [dataset (entry-datasets)
            none    [[] nil]
            :let [before (triples dataset)]]
      (testing "a release without changes changes nothing"
        (bootstrap/apply-changes! dataset none)
        (is (= before (triples dataset))
            "whether its file is empty or no file is set")))
    (doseq [dataset (entry-datasets)]
      (testing "a change that makes an entry that the data has stops them all"
        (is (thrown-with-msg? ExceptionInfo #"the data already has"
                              (bootstrap/apply-changes!
                                dataset [add-sense again])))
        (is (= #{:dn/sense-1} (senses dataset)))))))

(deftest temporary-ids
  (doseq [dataset (entry-datasets)]
    (is (thrown-with-msg? ExceptionInfo #"temporary IDs"
                          (bootstrap/apply-changes!
                            dataset
                            [{:add #{[:dn/entry-1 :ontolex/sense :dn/new-sense-1]}}])))
    (is (= #{:dn/sense-1} (senses dataset)))))

(deftest derived-values
  (doseq [dataset (datasets synset)]
    (bootstrap/add-in-scheme! dataset)
    (bootstrap/regenerate-synset-labels! dataset)
    (bootstrap/regenerate-evoked-synsets! dataset)
    (let [g      (theo/named-graph dataset prefix/dn-graph)
          values (fn [s p] (set (map last (theo/triples g [s p '_]))))]
      (is (= #{#rdf/langstring ["{hund_1§1; køter_§1}" "da"]}
             (values :dn/synset-1 :rdfs/label)))
      (is (= #{:dn/synset-1} (values :dn/word-2 :ontolex/evokes)))
      (is (= #{"<https://wordnet.dk/dannet/data>"}
             (values :dn/sense-2 :skos/inScheme))))))
