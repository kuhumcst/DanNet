(ns dk.cst.dannet.web.instance-test
  "Tests for the merged changes that a site shows on top of its release,
  and for whether it has the editor."
  (:require [clojure.test :refer [deftest is testing]]
            [dk.cst.theophrastus :as theo]
            [dk.cst.dannet.db.bootstrap :as bootstrap]
            [dk.cst.dannet.prefix :as prefix]
            [dk.cst.dannet.release :as release]
            [dk.cst.dannet.test-util :as util]
            [dk.cst.dannet.web.instance :as instance])
  (:import [clojure.lang ExceptionInfo]
           [java.io IOException]))

(deftest editor
  (let [editor? (fn [opts]
                  (with-redefs [instance/dannet-opts (atom opts)]
                    (instance/editor?)))]
    (is (true? (editor? {:changes "../DanNet-changes/merged.edn"}))
        "a site whose options name a merged file has the editor")
    (is (false? (editor? {}))
        "and a site without one doesn't")))

(deftest merged-changes
  (let [found (fn [file between-releases?]
                (with-redefs [release/between-releases? between-releases?]
                  (instance/merged-changes file)))
        file  "test/change-files/merged-files/fine.edn"]
    (is (= {:release "2000-01-01"
            :files   [{:name "2000-02-01T1000-lexfile.edn" :changes 1}
                      {:name "2000-02-02T1000-a-sense.edn" :changes 1}]}
           (dissoc (found file true) :changes))
        "a site shows the merged changes of the file that is set")
    (is (= 2 (count (:changes (found file true)))))
    (is (nil? (found file false))
        "but not while a release is being produced")
    (is (nil? (found nil true))
        "nor when no file is set")
    (is (thrown? IOException (found "nowhere/merged.edn" true))
        "a file that is set and isn't there stops the site")
    (is (thrown? ExceptionInfo
                 (found "test/change-files/not-merged-files/a-change-file.edn"
                        true))
        "and so does one that isn't a merged file")))

(deftest with-merged
  (let [dannet (bootstrap/dataset->db (util/ttl->dataset "
@prefix dn: <https://wordnet.dk/dannet/data/> .
@prefix owl: <http://www.w3.org/2002/07/owl#> .
@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
<https://wordnet.dk/dannet/data> owl:versionInfo \"2000-01-01\" .
dn:word-1 rdfs:label \"hund\" ."))
        merged {:release "2000-01-01"
                :files   [{:name "a.edn" :changes 1} {:name "b.edn" :changes 1}]
                :changes [{:retract #{[:dn/word-1 :rdfs/label "hund"]}
                           :add     #{[:dn/word-1 :rdfs/label "hunde"]}}
                          {:add #{[:dn/word-1 :rdfs/seeAlso '_b1]
                                  ['_b1 :rdfs/label "en note"]}}]}
        site   (instance/with-merged dannet nil merged)
        label  (fn [g] (:rdfs/label (theo/entity g :dn/word-1)))
        note   (fn [db]
                 (last (first (theo/triples
                                (:dn db) '[:dn/word-1 :rdfs/seeAlso _]))))]
    (is (= "hunde"
           (label (:dn site))
           (label (:base site))
           (label (:inference site)))
        "what a site shows has the merged changes")
    (is (identical? (:dataset dannet) (:dataset site)))
    (is (= "hund"
           (label (:dn dannet))
           (label (theo/named-graph (:dataset site) prefix/dn-graph)))
        "and its database still holds the release")
    (is (= merged (:merged site)))
    (is (= '_b.0.b1
           (note site)
           (note (instance/with-merged dannet nil merged)))
        "a node that a merged change makes has the same label each time")
    (is (thrown-with-msg? ExceptionInfo
                          #"for the release 2000-06-01, and the database holds 2000-01-01"
                          (instance/with-merged
                            dannet nil (assoc merged :release "2000-06-01")))
        "changes for another release are refused")
    (is (thrown-with-msg? ExceptionInfo
                          #"the database holds no release that it names"
                          (instance/with-merged
                            (bootstrap/dataset->db (util/ttl->dataset "
@prefix dn: <https://wordnet.dk/dannet/data/> .
@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
dn:word-1 rdfs:label \"hund\" ."))
                            nil merged)))))
