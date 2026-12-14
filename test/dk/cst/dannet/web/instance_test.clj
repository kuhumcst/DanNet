(ns dk.cst.dannet.web.instance-test
  "Tests for the two views of a site, the release and the release with the
  merged changes on top, and for whether a site has the editor."
  (:require [clojure.core.memoize :as memo]
            [clojure.java.io :as io]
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
            [dk.cst.dannet.db.query :as q]
            [dk.cst.dannet.db.stats :as stats]
            [dk.cst.dannet.prefix :as prefix]
            [dk.cst.dannet.release :as release]
            [dk.cst.dannet.test-util :as util]
            [dk.cst.dannet.web.instance :as instance])
  (:import [clojure.lang ExceptionInfo]
           [java.io File]))

(deftest editor
  (let [editor? (fn [opts]
                  (with-redefs [instance/dannet-opts (atom opts)]
                    (instance/editor?)))]
    (is (true? (editor? {:changes "../DanNet-changes/merged.edn"}))
        "a site whose options name a merged file has the editor")
    (is (false? (editor? {}))
        "and a site without one doesn't")))

(deftest changes-repository
  (let [repository (fn [changes]
                     (with-redefs [instance/dannet-opts
                                   (atom {:changes changes})]
                       (instance/changes-repository)))
        address    "https://github.com/kuhumcst/DanNet-changes"]
    (is (= address (repository address))
        "a site that fetches its merged file from GitHub")
    (is (nil? (repository "../DanNet-changes/merged.edn"))
        "a site with the path of a merged file")
    (is (nil? (repository nil))
        "a site without the editor")))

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

(defn- release-db
  "The db map of a site that holds the word hund in the release 2000-01-01."
  []
  (bootstrap/dataset->db (util/ttl->dataset "
@prefix dn: <https://wordnet.dk/dannet/data/> .
@prefix ontolex: <http://www.w3.org/ns/lemon/ontolex#> .
@prefix owl: <http://www.w3.org/2002/07/owl#> .
<https://wordnet.dk/dannet/data> owl:versionInfo \"2000-01-01\" .
dn:word-1 a ontolex:Word ;
  ontolex:canonicalForm [ ontolex:writtenRep \"hund\"@da ] .")))

(defn- site
  "The db map of release-db with the `merged` map on top."
  [merged]
  (instance/with-merged (release-db) nil merged))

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
  "Call `f` on a running site that holds the release of release-db and has
  no merged view yet."
  [f]
  (with-redefs [instance/db          (delay (release-db))
                instance/dannet-opts (atom {})
                instance/generation  (atom 0)
                instance/merged-view (atom nil)]
    (f)))

(defn- spelling
  "How the `view` of the running site writes the form of word-1."
  [{:keys [db] :as view}]
  (str (last (first (theo/triples (:dn @db) '[_ :ontolex/writtenRep _])))))

(defn- cached
  "The keys in the page cache for the inference graph of the `db` map."
  [db]
  (filter #(identical? (:inference db) (first %))
          (keys (memo/snapshot q/expanded-entity))))

(defn- soon?
  "Does `pred` return true within five seconds?"
  [pred]
  (loop [tries 50]
    (cond
      (pred) true
      (zero? tries) false
      :else (do (Thread/sleep 100) (recur (dec tries))))))

(deftest views-of-a-site
  (with-site
    (fn []
      (is (= "hund" (spelling (instance/editor-view)))
          "an editor works from the release while the site has no merged view")
      (instance/reload-merged! (merged (respell "hund" "hunde")))
      (is (= "hunde" (spelling (instance/editor-view)))
          "and from the merged changes once it has one")
      (is (= "hund" (spelling (instance/release-view)))
          "a reader keeps seeing the release")
      (is (nil? (:merged @instance/db))
          "whose db map never has the merged changes"))))

(deftest reloading-merged-changes
  (let [one    (merged (respell "hund" "hunde"))
        two    (merged (respell "hund" "hunde") (respell "hunde" "hunden"))
        shown  #(spelling (instance/editor-view))]
    (with-site
      (fn []
        (instance/reload-merged! one)
        (is (= "hunde" (shown)))
        (let [old     @(:db (instance/editor-view))
              release @instance/db]
          (q/expanded-entity (:inference old) :dn/word-1)
          (q/expanded-entity (:inference release) :dn/word-1)
          (instance/reload-merged! two)
          (is (= "hunden" (shown))
              "the merged view has the changes of the new map")
          (is (= two (:merged @(:db (instance/editor-view)))))
          (is (identical? (:dataset release)
                          (:dataset @(:db (instance/editor-view))))
              "on the database that the site has open")
          (let [{:keys [search-index autocomplete]} (instance/editor-view)]
            (is (some #{"hunden"} (:ks @search-index))
                "and what it keeps from its data follows")
            (is (= ["hunden"] (autocomplete "hunden"))))
          (is (pos? @instance/generation)
              "and the generation is incremented")
          (is (empty? (cached old))
              "a page that was read from the replaced view is forgotten")
          (is (seq (cached release))
              "and a page of the release is kept")
          (testing "a request that started before the reload and finishes after"
            (q/expanded-entity (:inference old) :dn/word-1)
            (is (seq (cached old))
                "adds a page for the replaced view to the cache again")
            (instance/forget-replaced!)
            (is (empty? (cached old)) "forget-replaced! drops that page")
            (is (seq (cached release)) "and keeps the pages of the release")))
        (is (= "hund" (spelling (instance/release-view)))
            "the release is as it was")
        (testing "changes that can't be shown leave the site as it is"
          (let [before     (instance/editor-view)
                generation @instance/generation]
            (is (thrown? ExceptionInfo
                         (instance/reload-merged!
                           (merged (respell "kat" "katte"))))
                "a change that the release doesn't fit")
            (is (thrown? ExceptionInfo
                         (instance/reload-merged!
                           (assoc two :release "2000-06-01")))
                "changes for another release")
            (is (identical? before (instance/editor-view)))
            (is (= generation @instance/generation))
            (is (= "hunden" (shown)))))
        (testing "a reload that fails while building leaves the site unchanged"
          (let [before     (instance/editor-view)
                generation @instance/generation
                broken     (fn [db]
                             (delay (throw (ex-info "can't be built" {}))))]
            (with-redefs-fn {#'instance/->search-index broken}
              #(is (thrown? ExceptionInfo (instance/reload-merged! (merged)))))
            (is (identical? before (instance/editor-view))
                "the view is only replaced once everything is built")
            (is (= generation @instance/generation))
            (is (= "hunden" (shown)))))
        (testing "a map with fewer changes takes the others away again"
          (instance/reload-merged! (merged))
          (is (= "hund" (shown))))
        (testing "a view of a database that the site has left isn't shown"
          (let [before  (instance/editor-view)
                index   @#'instance/->search-index
                ;; as reset-db! does while the view is being built
                replace (fn [db]
                          (alter-var-root #'instance/db
                                          (constantly (delay (release-db))))
                          (index db))]
            (with-redefs-fn {#'instance/->search-index replace}
              #(is (thrown-with-msg? ExceptionInfo #"database was replaced"
                                     (instance/reload-merged! one))))
            (is (identical? before (instance/editor-view)))))))))

(deftest awaiting-the-merged-file
  (let [awaiting? (fn [watch view problem]
                    (with-redefs [instance/merged-watch   (atom watch)
                                  instance/merged-view    (atom view)
                                  instance/merged-problem (atom problem)]
                      (instance/awaiting-merged?)))]
    (is (awaiting? :a-watch nil nil)
        "a site that watches a merged file and hasn't taken it in yet")
    (is (not (awaiting? :a-watch {:db (delay {})} nil))
        "but not once it has its merged view")
    (is (not (awaiting? :a-watch nil "It is for another release"))
        "nor when it couldn't use the file, and so shows the release")
    (is (not (awaiting? nil nil nil))
        "nor a site that watches no merged file")))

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
        shown    #(spelling (instance/editor-view))]
    (try
      (with-site
        (fn []
          (testing "a site that has just started"
            (write! "[]")
            (is (string? (:value (take! nil))))
            (is (= "hund" (shown))
                "shows the release in edit mode when its file can't be used")
            (write! one)
            (is (nil? (:value (take! nil))))
            (is (= "hunde" (shown)) "and the merged changes when it can"))
          (let [before (instance/editor-view)]
            (is (nil? (:value (take! nil))))
            (is (identical? before (instance/editor-view))
                "a file that matches what the site shows changes nothing"))
          (write! two)
          (let [taken (take! nil)]
            (is (nil? (:value taken)))
            (is (= "hunden" (shown)) "a changed file is loaded")
            (is (zero? (warnings taken))))
          (let [before (instance/editor-view)]
            (doseq [[what text]
                    {"a text that isn't a merged file" "[]"
                     "a file with a key from a newer version of DanNet"
                     (str "{:format 2 " (subs (repository/merged-text two) 1))
                     "changes for another release"
                     (repository/merged-text (assoc two :release "2000-06-01"))
                     "a change that the release doesn't fit"
                     (repository/merged-text (merged (respell "kat" "katte")))}]
              (write! text)
              (let [taken (take! nil)]
                (is (string? (:value taken)) what)
                (is (= 1 (warnings taken)) what)
                (is (identical? before (instance/editor-view)) what)
                (is (zero? (warnings (take! (:value taken))))
                    "the same reason is only logged once")))
            (io/delete-file file)
            (let [taken (take! nil)]
              (is (string? (:value taken)) "a file that is gone")
              (is (= 1 (warnings taken)))
              (is (identical? before (instance/editor-view)))))
          (testing "a file that can be loaded again is shown"
            (write! three)
            (is (zero? (warnings (take! "gone"))))
            (is (= "hundene" (shown)))
            (write! one)
            (take! nil)
            (is (= "hunde" (shown)) "also one with fewer changes"))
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
              (is (= "hunde" (shown)) "and the site is unchanged meanwhile")
              (is (nil? (:value (take! "can't be built"))))
              (is (= "hunden" (shown))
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
        (instance/unwatch-merged!))))
  (testing "stopping the watch lets a check that is running finish"
    (let [started  (promise)
          finished (atom false)]
      (with-redefs [instance/dannet-opts     (atom {:changes "merged.edn"})
                    instance/take-in-merged! (fn [_ _]
                                               (deliver started true)
                                               (Thread/sleep 200)
                                               (reset! finished true)
                                               nil)]
        (instance/watch-merged!)
        (deref started 5000 nil)
        (instance/unwatch-merged!)
        (is @finished "an interrupt would have ended its sleep"))))
  (testing "a failing clean-up doesn't stop the check of the file"
    (let [checked (promise)]
      (with-redefs [instance/dannet-opts      (atom {:changes "merged.edn"})
                    instance/forget-replaced! #(throw (ex-info "broken" {}))
                    instance/take-in-merged!  (fn [_ _]
                                                (deliver checked true)
                                                nil)]
        (try
          (instance/watch-merged!)
          (is (deref checked 5000 false))
          (finally
            (instance/unwatch-merged!))))))
  (testing "the first check is made right away"
    (let [file (File/createTempFile "merged" ".edn")]
      (spit file (repository/merged-text (merged (respell "hund" "hunde"))))
      (try
        (with-site
          (fn []
            (swap! instance/dannet-opts assoc :changes (str file))
            (with-redefs [release/between-releases? true]
              (instance/watch-merged!)
              (is (soon? #(= "hunde" (spelling (instance/editor-view))))
                  "so a site that has just started gets its merged view")
              (testing "and every check drops the pages of a replaced view"
                (let [replaced @(:db (instance/editor-view))]
                  (instance/reload-merged! (repository/read-merged file))
                  ;; a request that started before the reload finishes after
                  (q/expanded-entity (:inference replaced) :dn/word-1)
                  (instance/watch-merged!)
                  (is (soon? #(empty? (cached replaced)))))))))
        (finally
          (instance/unwatch-merged!)
          (io/delete-file file true))))))
