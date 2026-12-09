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
        file  "test/change-files/real-data/fine.edn"]
    (is (seq (found file true))
        "a site shows the merged changes of the file that is set")
    (is (nil? (found file false))
        "but not while a release is being produced")
    (is (nil? (found nil true))
        "nor when no file is set")
    (is (thrown? IOException (found "nowhere/merged.edn" true))
        "a file that is set and isn't there stops the site")
    (is (thrown? ExceptionInfo
                 (found "test/change-files/not-change-files/words.edn" true))
        "and so does one that isn't a change file")))

(deftest with-merged
  (let [dannet (bootstrap/dataset->db (util/ttl->dataset "
@prefix dn: <https://wordnet.dk/dannet/data/> .
@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
dn:word-1 rdfs:label \"hund\" ."))
        change {:retract #{[:dn/word-1 :rdfs/label "hund"]}
                :add     #{[:dn/word-1 :rdfs/label "hunde"]}}
        merged (instance/with-merged dannet nil [change])
        label  (fn [g] (:rdfs/label (theo/entity g :dn/word-1)))]
    (is (= "hunde"
           (label (:dn merged))
           (label (:base merged))
           (label (:inference merged)))
        "what a site shows has the merged changes")
    (is (identical? (:dataset dannet) (:dataset merged)))
    (is (= "hund"
           (label (:dn dannet))
           (label (theo/named-graph (:dataset merged) prefix/dn-graph)))
        "and its database still holds the release")
    (is (= [change] (:merged merged)))))
