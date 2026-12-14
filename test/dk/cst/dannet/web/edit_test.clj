(ns dk.cst.dannet.web.edit-test
  "Tests for the limits on the work that a route does on a change file, and
  for what a check starts from."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [taoensso.telemere :as t]
            [dk.cst.dannet.change :as change]
            [dk.cst.dannet.db.bootstrap :as bootstrap]
            [dk.cst.dannet.test-util :as util]
            [dk.cst.dannet.web.edit :as edit]
            [dk.cst.dannet.web.instance :as instance])
  (:import [java.io ByteArrayInputStream]))

(defn- request
  "A Ring request with the `bytes` as its body."
  [bytes]
  {:body (ByteArrayInputStream. (byte-array bytes))})

(deftest limited-work
  (let [file   (fn [file _] file)
        change {:retract #{[:dn/word-1 :rdfs/label "kat"]}}
        throw! (fn [e] (edit/limited (request (.getBytes "[]"))
                                     (fn [_ _] (throw e))))]
    (is (= {:changes []} (edit/limited (request (.getBytes "[]")) file)))
    (is (= {:base [] :changes [change]}
           (edit/limited (request (.getBytes (pr-str {:base    []
                                                      :changes [change]})))
                         file))
        "a file can have a base")
    (is (= {:refused :too-large}
           (edit/limited {:headers {"content-length" "99999999"}} file))
        "a body that says it is too large isn't read")
    (is (= {:error "Not a change file"}
           (edit/limited
             {:body (io/input-stream
                      (io/resource (str "change-files/not-change-files/"
                                        "bytes-that-arent-utf-8.edn")))}
             file))
        "bytes that aren't UTF-8")
    (is (= {:error "Not a change file"} (edit/limited {} file))
        "a request without a body")
    (is (= (str "The file has a key that this version of DanNet doesn't know: "
                ":format")
           (:error (edit/limited
                     (request (.getBytes (pr-str {:format  2
                                                  :changes [change]})))
                     file)))
        "a key of a newer version of DanNet is refused and not skipped")
    (is (= "The file is a merged file, not a change file"
           (:error (edit/limited
                     (request (.getBytes (pr-str {:release "2000-01-01"
                                                  :files   []
                                                  :changes []})))
                     file)))
        "a merged file is named as what it is")
    (is (= {:error "It matches 0 times" :change change}
           (throw! (ex-info "It matches 0 times" {:change change})))
        "a change that can't be made")
    ;; the failures are logged, which the test output can do without
    (t/with-min-level :fatal
      (do
        (is (= {:refused :failed} (throw! (IllegalStateException. "x")))
            "whatever else goes wrong is a refusal and never thrown")
        (is (= {:refused :failed} (throw! (StackOverflowError.))))))))

(deftest size-limits
  (let [of-size (fn [n]
                  (let [text (apply str (repeat n "x"))]
                    [{:add #{[:dn/word-1 :rdfs/comment text]}}]))
        limited (fn [body]
                  (edit/limited (request (.getBytes (pr-str body)))
                                (fn [_ _] :done)))]
    (is (= :done (limited (of-size 1000))))
    (is (= {:refused :too-large}
           (limited (of-size change/max-file-bytes)))
        "a file over 1 MB")
    (testing "a check with a base has a limit for each"
      (is (= :done
             (limited {:base    (of-size (* 2 change/max-file-bytes))
                       :changes (of-size 1000)}))
          "the base can be larger than a file")
      (is (= {:refused :too-large}
             (limited {:base    (of-size 1000)
                       :changes (of-size change/max-file-bytes)}))
          "the file is as limited as it is without a base")
      (is (= {:refused :too-large}
             (limited {:base    (of-size edit/max-base-bytes)
                       :changes (of-size 1000)}))
          "and so is the base"))
    (is (= {:refused :too-large}
           (edit/limited (request (+ 1 change/max-file-bytes
                                     edit/max-base-bytes))
                         (fn [_ _] :done)))
        "a body that is larger than both together isn't read to its end")))

(defn- relabel
  "A change that gives word-1 the label `to` in place of `from`."
  [from to]
  {:retract #{[:dn/word-1 :rdfs/label from]}
   :add     #{[:dn/word-1 :rdfs/label to]}})

(def site
  "The db map of a site that holds the word hund in the release 2000-01-01,
  with one merged file on top that relabels it hunde."
  (delay
    (instance/with-merged
      (bootstrap/dataset->db (util/ttl->dataset "
@prefix dn: <https://wordnet.dk/dannet/data/> .
@prefix owl: <http://www.w3.org/2002/07/owl#> .
@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
<https://wordnet.dk/dannet/data> owl:versionInfo \"2000-01-01\" .
dn:word-1 rdfs:label \"hund\" ."))
      nil
      {:release "2000-01-01"
       :files   [{:name "2000-02-01T1000-plural.edn" :changes 1}]
       :changes [(relabel "hund" "hunde")]})))

(deftest base-of-a-check
  (let [check (fn [body]
                (with-redefs [instance/merged-view (atom {:db site})]
                  (-> {:request (request (.getBytes (pr-str body)))}
                      ((:enter edit/check-ic))
                      (get-in [:content :check]))))
        made? #(contains? (check %) :results)]
    (testing "a file without a base"
      (is (made? [(relabel "hunde" "hundene")])
          "is checked on top of the merged changes of the site")
      (is (not (made? [(relabel "hund" "hundene")]))
          "so a change to the release as it was can't be made"))
    (testing "a base in the request takes their place"
      (is (made? {:base    [(relabel "hund" "hunden")]
                  :changes [(relabel "hunden" "hundene")]}))
      (is (made? {:base [] :changes [(relabel "hund" "hundene")]})
          "also an empty one, which leaves the release")
      (is (not (made? {:base [] :changes [(relabel "hunde" "hundene")]}))))
    (testing "a site that hasn't taken in its merged file yet"
      (with-redefs [instance/awaiting-merged? (constantly true)]
        (is (= {:refused :busy} (check [(relabel "hunde" "hundene")]))
            "refuses a check without a base, which would miss the changes")
        (is (made? {:base [] :changes [(relabel "hund" "hundene")]})
            "and makes one with a base")))))

(deftest changes-page
  (let [opts    {:changes "https://github.com/o/r"}
        content (fn [problem]
                  (with-redefs [instance/merged-view    (atom {:db site})
                                instance/merged-problem (atom problem)
                                instance/dannet-opts    (atom opts)]
                    (:content ((:enter edit/changes-ic) {:request {}}))))]
    (is (= {:release        "2000-01-01"
            :merged-files   [{:name "2000-02-01T1000-plural.edn" :changes 1}]
            :merged-problem nil
            :repository     (:changes opts)}
           (dissoc (content nil) :languages))
        "the page says which release and which merged files the site shows")
    (is (= "It is for another release"
           (:merged-problem (content "It is for another release")))
        "and why the site couldn't load its merged file, when it couldn't")))

(deftest answers-that-arent-kept
  (doseq [[path method interceptors] edit/routes
          :when (= :get method)]
    (is (some #{edit/no-store-ic} interceptors)
        (str path " always reads the merged changes, so a browser never"
             " keeps its answer"))))
