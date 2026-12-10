(ns dk.cst.dannet.web.instance-test
  "Tests for the merged changes that a site shows on top of its release,
  and for whether it has the editor."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [taoensso.telemere :as t]
            [dk.cst.theophrastus :as theo]
            [dk.cst.theophrastus.term :as term]
            [dk.cst.dannet.change.repository :as repository]
            [dk.cst.dannet.db.bootstrap :as bootstrap]
            [dk.cst.dannet.db.export.csv :as csv]
            [dk.cst.dannet.db.export.dmlex :as dmlex]
            [dk.cst.dannet.db.export.rdf :as rdf]
            [dk.cst.dannet.db.export.wn-lmf :as wn-lmf]
            [dk.cst.dannet.db.stats :as stats]
            [dk.cst.dannet.prefix :as prefix]
            [dk.cst.dannet.release :as release]
            [dk.cst.dannet.test-util :as util]
            [dk.cst.dannet.web.instance :as instance])
  (:import [clojure.lang ExceptionInfo]
           [java.io File IOException]))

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

(defn- respell
  "A change that gives the form of word-1 that is written `from` the
  spelling `to`."
  [from to]
  {:where   '[[:dn/word-1 :ontolex/canonicalForm ?f]]
   :retract #{['?f :ontolex/writtenRep (term/->LangString from "da")]}
   :add     #{['?f :ontolex/writtenRep (term/->LangString to "da")]}})

(defn- merged
  "A merged map of the `changes`, each from a file of its own."
  [& changes]
  {:release "2000-01-01"
   :files   (vec (map-indexed (fn [i _] {:name (str "file-" i ".edn") :changes 1})
                              changes))
   :changes (vec changes)})

(defn- conj-change
  "The `merged` map with the `change` as one more file."
  [{:keys [files] :as merged} change]
  (-> merged
      (update :files conj {:name (str "file-" (count files) ".edn") :changes 1})
      (update :changes conj change)))

(defn- site
  "The db map of a site that holds the word hund in the release 2000-01-01
  and shows the `merged` map on top."
  [merged]
  (instance/with-merged
    (bootstrap/dataset->db (util/ttl->dataset "
@prefix dn: <https://wordnet.dk/dannet/data/> .
@prefix ontolex: <http://www.w3.org/ns/lemon/ontolex#> .
@prefix owl: <http://www.w3.org/2002/07/owl#> .
<https://wordnet.dk/dannet/data> owl:versionInfo \"2000-01-01\" .
dn:word-1 a ontolex:Word ;
  ontolex:canonicalForm [ ontolex:writtenRep \"hund\"@da ] ."))
    nil merged))

(deftest exports-of-a-site-with-merged-changes
  (let [site    (site (merged (respell "hund" "hunde")))
        refused #"merged changes on top of the release 2000-01-01"]
    (is (nil? (release/assert-no-merged-changes (dissoc site :merged)))
        "a db map that holds its release alone can be exported")
    (testing "the exports and the statistics refuse the site"
      (is (thrown-with-msg? ExceptionInfo refused (rdf/export-rdf! site)))
      (is (thrown-with-msg? ExceptionInfo refused (csv/export-csv! site)))
      (is (thrown-with-msg? ExceptionInfo refused (wn-lmf/run-queries site)))
      (is (thrown-with-msg? ExceptionInfo refused (dmlex/run-queries site)))
      (is (thrown-with-msg? ExceptionInfo refused (stats/current-stats site)))
      (is (thrown-with-msg? ExceptionInfo refused
                            (stats/link-stats stats/legacy-dir site)))
      (is (thrown-with-msg? ExceptionInfo refused
                            (stats/export-relation-mapping! site))))))

(defn- with-site
  "Call `f` with the db map `site` as the running site, and put the site and
  what it keeps from its data back afterwards."
  [site f]
  (with-redefs [instance/db                    (delay site)
                instance/dannet-opts           (atom {})
                instance/generation            (atom 0)
                instance/hypernym-graph        instance/hypernym-graph
                instance/hyponym-graph         instance/hyponym-graph
                instance/meronym-graph         instance/meronym-graph
                instance/search-index          instance/search-index
                instance/superproperty-closure instance/superproperty-closure
                instance/synset-rels           instance/synset-rels]
    (f)))

(defn- spelling
  "How the running site writes the form of word-1."
  []
  (str (last (first (theo/triples (:dn @instance/db)
                                  '[_ :ontolex/writtenRep _])))))

(deftest reloading-merged-changes
  (let [one  (merged (respell "hund" "hunde"))
        two  (merged (respell "hund" "hunde") (respell "hunde" "hunden"))
        site (site one)]
    (with-site site
      (fn []
        (is (= "hunde" (spelling)))
        (instance/reload-merged! two)
        (is (= "hunden" (spelling))
            "the site shows the changes of the new map")
        (is (= two (:merged @instance/db)))
        (is (identical? (:dataset site) (:dataset @instance/db))
            "on the database that it had open")
        (is (some #{"hunden"} (:ks @instance/search-index))
            "and what it keeps from its data follows")
        (is (pos? @instance/generation)
            "and the generation is incremented")
        (testing "changes that can't be shown leave the site as it is"
          (let [before     @instance/db
                generation @instance/generation]
            (is (thrown? ExceptionInfo
                         (instance/reload-merged!
                           (merged (respell "kat" "katte"))))
                "a change that the release doesn't fit")
            (is (thrown? ExceptionInfo
                         (instance/reload-merged!
                           (assoc two :release "2000-06-01")))
                "changes for another release")
            (is (identical? before @instance/db))
            (is (= generation @instance/generation))
            (is (= "hunden" (spelling)))))
        (testing "a reload that fails while building leaves the site unchanged"
          (let [before     @instance/db
                index      @instance/search-index
                generation @instance/generation
                broken     (fn [db]
                             (delay (throw (ex-info "can't be built" {}))))]
            (with-redefs-fn {#'instance/->search-index broken}
              #(is (thrown? ExceptionInfo (instance/reload-merged! (merged)))))
            (is (identical? before @instance/db)
                "the database is only replaced once everything is built")
            (is (identical? index @instance/search-index))
            (is (= generation @instance/generation))
            (is (= "hunden" (spelling)))))
        (testing "a map with fewer changes takes the others away again"
          (instance/reload-merged! (merged))
          (is (= "hund" (spelling))))))))

(deftest taking-in-a-merged-file
  (let [one      (merged (respell "hund" "hunde"))
        two      (merged (respell "hund" "hunde") (respell "hunde" "hunden"))
        three    (conj-change two (respell "hunden" "hundene"))
        file     (File/createTempFile "merged" ".edn")
        write!   #(spit file (if (string? %) % (repository/merged-text %)))
        take!    (fn [warned]
                   (t/with-signals (instance/take-in-merged! file warned)))
        warnings (fn [{:keys [signals]}]
                   (count (filter (comp #{:warn} :level) signals)))
        site     (site one)]
    (try
      (with-site site
        (fn []
          (write! one)
          (is (nil? (:value (take! nil))))
          (is (identical? site @instance/db)
              "a file that matches what the site shows changes nothing")
          (write! two)
          (let [taken (take! nil)]
            (is (nil? (:value taken)))
            (is (= "hunden" (spelling)) "a changed file is loaded")
            (is (zero? (warnings taken))))
          (let [before @instance/db]
            (doseq [[what text]
                    {"a text that isn't a merged file" "[]"
                     "changes for another release"
                     (repository/merged-text (assoc two :release "2000-06-01"))
                     "a change that the release doesn't fit"
                     (repository/merged-text (merged (respell "kat" "katte")))}]
              (write! text)
              (let [taken (take! nil)]
                (is (string? (:value taken)) what)
                (is (= 1 (warnings taken)) what)
                (is (identical? before @instance/db) what)
                (is (zero? (warnings (take! (:value taken))))
                    "the same reason is only logged once")))
            (io/delete-file file)
            (let [taken (take! nil)]
              (is (string? (:value taken)) "a file that is gone")
              (is (= 1 (warnings taken)))
              (is (identical? before @instance/db))))
          (testing "a file that can be loaded again is shown"
            (write! three)
            (is (zero? (warnings (take! "gone"))))
            (is (= "hundene" (spelling)))
            (write! one)
            (take! nil)
            (is (= "hunde" (spelling)) "also one with fewer changes"))
          (testing "a reload that fails while building is tried again"
            (let [builds (atom 0)
                  broken (fn [db]
                           (swap! builds inc)
                           (delay (throw (ex-info "can't be built" {}))))
                  _      (write! two)
                  failed (with-redefs-fn {#'instance/->search-index broken}
                           #(vector (take! nil) (take! "can't be built")))]
              (is (= 2 @builds) "once per call while the file isn't shown")
              (is (= [1 0] (map warnings failed))
                  "with one warning for the same reason")
              (is (= "hunde" (spelling)) "and the site is unchanged meanwhile")
              (is (nil? (:value (take! "can't be built"))))
              (is (= "hunden" (spelling))
                  "the next call loads the file once it can be built")))))
      (finally
        (io/delete-file file true)))))

(deftest watching-the-merged-file
  (with-redefs [instance/dannet-opts (atom {})]
    (instance/watch-merged!)
    (is (nil? @instance/merged-watch)
        "a site without a merged file watches nothing"))
  (with-redefs [instance/dannet-opts (atom {:changes "nowhere/merged.edn"})]
    (try
      (instance/watch-merged!)
      (is (some? @instance/merged-watch) "a site with one does")
      (with-redefs [release/between-releases? false]
        (instance/watch-merged!)
        (is (nil? @instance/merged-watch)
            "but not while a release is being produced"))
      (finally
        (instance/unwatch-merged!)))))
