(ns dk.cst.dannet.change.repository-test
  "Tests for the jobs of the repository that holds the change files."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is]]
            [dk.cst.dannet.bad-files :as bad]
            [dk.cst.dannet.change :as change]
            [dk.cst.dannet.change.repository :as repository]
            [dk.cst.dannet.web.ui.edit.changes :as changes])
  (:import [clojure.lang ExceptionInfo]
           [java.nio.file Files]
           [java.nio.file.attribute FileAttribute]))

(defn- with-dir
  "Call `f` with a new directory that has the `files`, a map of a path to
  a text, and delete the directory afterwards."
  [files f]
  (let [dir (.toFile (Files/createTempDirectory
                       "repository" (make-array FileAttribute 0)))]
    (try
      (doseq [[path text] files]
        (io/make-parents (io/file dir path))
        (spit (io/file dir path) text))
      (f dir)
      (finally
        (run! io/delete-file (reverse (file-seq dir)))))))

(deftest change-files
  (with-dir {"b.edn" "[]" "a.edn" "[]" "notes.txt" ""}
    (fn [dir]
      (is (= [(io/file dir "a.edn") (io/file dir "b.edn")]
             (repository/change-files dir))
          "only the change files, sorted by name"))))

(deftest merged-files
  (with-dir {"b.edn" "[{:add #{[:dn/word-1 :rdfs/comment \"b\"]}}]"
             "a.edn" (str "[;; first\n {:add #{[:dn/word-1 :rdfs/comment \"a\"]}}"
                          " {:add #{[:dn/word-1 :rdfs/comment \"a2\"]}}]")
             "none.edn" "[]"}
    (fn [dir]
      (let [merged (repository/merged dir "2000-01-01")
            file   (io/file dir "merged")]
        (is (= {:release "2000-01-01"
                :files   [{:name "a.edn" :changes 2}
                          {:name "b.edn" :changes 1}
                          {:name "none.edn" :changes 0}]
                :changes [{:add #{[:dn/word-1 :rdfs/comment "a"]}}
                          {:add #{[:dn/word-1 :rdfs/comment "a2"]}}
                          {:add #{[:dn/word-1 :rdfs/comment "b"]}}]}
               merged)
            "the files and their changes, in the order of the file names")
        (spit file (repository/merged-text merged))
        (is (= merged (repository/read-merged file))
            "its text reads back as the same map")
        (spit file (str "{:format 2 " (subs (slurp file) 1)))
        (is (thrown-with-msg? clojure.lang.ExceptionInfo
                              #"merged has a key .* doesn't know: :format"
                              (repository/read-merged file))
            "a file with a key from a newer version of DanNet is refused")
        (spit file (repository/merged-text
                     (assoc-in merged [:files 0 :pull-request] 7)))
        (is (thrown-with-msg? clojure.lang.ExceptionInfo
                              #"merged has a key .* doesn't know: :pull-request"
                              (repository/read-merged file))
            "and so is one of its files with such a key")
        (is (= ["a.0" "a.1" "b.0"] (repository/places merged))
            "each change is named after its file and its place there")))))

(deftest merged-files-with-nothing
  (with-dir {}
    (fn [dir]
      (let [merged (repository/merged dir "2000-01-01")
            file   (io/file dir "merged")]
        (is (= {:release "2000-01-01" :files [] :changes []} merged))
        (spit file (repository/merged-text merged))
        (is (= merged (repository/read-merged file)))
        (is (empty? (repository/places merged)))))))

(deftest fetched-text
  (with-dir {"merged.edn" "{:release \"første\"}"}
    (fn [dir]
      (let [url #(str (.toURI (io/file dir %)))]
        (is (= "{:release \"første\"}" (repository/fetch (url "merged.edn")))
            "the text at a URL, read as UTF-8")
        (is (thrown-with-msg? ExceptionInfo
                              #"missing\.edn couldn't be fetched: java\.io"
                              (repository/fetch (url "missing.edn")))
            "a URL with nothing behind it throws, and the message names it"))))
  (is (thrown-with-msg? ExceptionInfo
                        #"couldn't be fetched: java\.net\.ConnectException"
                        (repository/fetch "http://localhost:1/merged.edn"))
      "and so does a server that can't be reached"))

(deftest merged-file-of-a-repository
  (let [address "https://github.com/kuhumcst/DanNet-changes"
        url     (str "https://raw.githubusercontent.com/kuhumcst/DanNet-changes"
                     "/HEAD/merged.edn")
        merged  {:release "2000-01-01" :files [] :changes []}]
    (is (= url (repository/merged-url address))
        "the merged file on the default branch of a GitHub repository")
    (is (nil? (repository/merged-url "../DanNet-changes/merged.edn"))
        "the path of a file isn't a repository")
    (is (nil? (repository/merged-url (str address "/tree/main")))
        "and neither is another page of one")
    (with-redefs [repository/fetch {url (repository/merged-text merged)}]
      (is (= merged (repository/read-merged address))
          "the address of a repository reads as its merged file"))))

(deftest places-of-changes
  (let [places (fn [& files]
                 (repository/places
                   {:files (mapv (fn [[name n]] {:name name :changes n})
                                 (partition 2 files))}))]
    (is (= ["a.0" "c.0" "c.1"] (places "a.edn" 1 "c.edn" 2)))
    (is (= ["a.0" "b.0" "c.0" "c.1"] (places "a.edn" 1 "b.edn" 1 "c.edn" 2))
        "a file that lands between two others renames none of their changes")
    (is (= ["a.0" "a.1" "c.0" "c.1"] (places "a.edn" 2 "c.edn" 2))
        "a longer file renames none of the later files' changes")))

(deftest releases
  (with-dir {"released/2026-10-02/.gitkeep"    ""
             "released/2026-12-24/1.edn"       "[]"
             "released/2025-06-01/0.edn"       "[]"
             "released/notes.txt"              ""}
    (fn [dir]
      (is (= "2026-12-24" (repository/newest-release (io/file dir "released")))
          "the newest release that has a folder")))
  (with-dir {"released/.gitkeep" ""}
    (fn [dir]
      (is (nil? (repository/newest-release (io/file dir "released")))
          "none without a folder")
      (is (nil? (repository/newest-release (io/file dir "nowhere")))
          "nor without the directory"))))

(deftest not-merged-files
  (doseq [[what text] bad/not-merged-files]
    (with-dir {"merged.edn" text}
      (fn [dir]
        (is (thrown-with-msg? clojure.lang.ExceptionInfo
                              #"merged\.edn isn't a merged file"
                              (repository/read-merged
                                (io/file dir "merged.edn")))
            what))))
  (is (thrown? java.io.IOException
               (repository/read-merged "nowhere/merged.edn"))
      "a file that isn't there"))

(deftest accepted-files
  (with-dir {"changes/1.edn"
             "[{:add #{[:dn/synset-e5 :wn/hypernym :dn/synset-1]}}]"
             "changes/2.edn"
             "[{:add #{[:dn/new-synset-1 :wn/hypernym :dn/new-sense-1]}}]"
             "changes/3.edn"
             "[{:add #{[:dn/new-synset-1 :wn/hypernym :dn/synset-e5]}}]"
             "released/a/0.edn"
             "[{:add #{[:dn/sense-e7 :rdfs/comment \"x\"]}}]"}
    (fn [dir]
      (let [changes (io/file dir "changes")
            kept    (io/file dir "released")]
        (is (= [(io/file changes "2.edn") (io/file changes "3.edn")]
               (repository/accept-files! changes kept))
            "the files that had temporary IDs")
        (is (= "[{:add #{[:dn/synset-e6 :wn/hypernym :dn/sense-e8]}}]"
               (slurp (io/file changes "2.edn")))
            "count on from the files of this release and of earlier ones")
        (is (= "[{:add #{[:dn/synset-e7 :wn/hypernym :dn/synset-e5]}}]"
               (slurp (io/file changes "3.edn")))
            "and from each other, in the order of the names")
        (is (empty? (repository/accept-files! changes kept))
            "a second run changes nothing")
        (is (empty? (change/temporary-ids
                      (:changes (repository/merged changes "2000-01-01")))))))))

(deftest names
  (with-dir {"2026-12-07T1015-changes.edn" "[]"}
    (fn [dir]
      (is (empty? (repository/name-problems
                    dir (io/file dir "2026-12-08T0900-hund.edn"))))
      (is (= 1 (count (repository/name-problems
                        dir (io/file dir "hund.edn"))))
          "a name without the time")
      (is (= 1 (count (repository/name-problems
                        dir (io/file dir "2026-12-06T0900-hund.edn"))))
          "a name that sorts before a merged file")
      (is (empty? (repository/name-problems
                    dir (io/file dir "2026-12-07T1015-changes.edn")))
          "the file itself isn't one of the merged ones")
      (is (re-matches repository/file-name
                      (changes/file-name "2026-12-08T09:15:00.000Z"))
          "the name that the editor gives a file is one"))))

(deftest proposals
  (with-dir {"2026-12-07T1015-old.edn"
             "[{:add #{[:dn/word-1 :rdfs/comment \"a\"]}}]"
             "2026-12-08T0900-new.edn"
             "[{:add #{[:dn/word-1 :rdfs/comment \"b\"]}}]"
             "elsewhere/2026-12-08T0915-bad.edn"
             "not a change file {"}
    (fn [dir]
      (let [asked   (atom [])
            warning {:check {:results [{:severity   :sh/Warning
                                        :focus-node :dn/word-1
                                        :message    "Should have a note."}]}}
            answers (atom [{:status 503 :retry-after 0}
                           {:status 200 :body warning}])
            site    (fn [url body]
                      (swap! asked conj (change/try-read body))
                      (let [[answer] @answers]
                        (swap! answers rest)
                        answer))]
        (with-redefs [repository/post site]
          (is (= {:problems [] :warnings ["dn:word-1: Should have a note."]}
                 (repository/proposal
                   dir (io/file dir "2026-12-08T0900-new.edn") "a site"))
              "a file that only breaks a rule that warns")
          (is (= [{:base    [{:add #{[:dn/word-1 :rdfs/comment "a"]}}]
                   :changes [{:add #{[:dn/word-1 :rdfs/comment "b"]}}]}]
                 (distinct @asked))
              "the site is asked about the file on top of the others, and
              again when it is busy")
          (is (= 2 (count @asked)))
          (is (= [(str (io/file dir "elsewhere" "2026-12-08T0915-bad.edn")
                       " isn't a change file")]
                 (:problems (repository/proposal
                              dir (io/file dir "elsewhere"
                                           "2026-12-08T0915-bad.edn")
                              "a site")))
              "a file that can't be read isn't sent"))))))

(deftest answers
  (is (empty? (repository/check-problems
                {:conforms? false
                 :results   [{:severity :sh/Warning :focus-node :dn/synset-1
                              :message  "A synset should have a hypernym."}]}))
      "a warning stops nothing")
  (is (= ["dn:word-1: A word must have a part of speech."]
         (repository/check-problems
           {:results [{:severity   :sh/Violation
                       :focus-node :dn/word-1
                       :message    "A word must have a part of speech."}]})))
  (is (= 1 (count (repository/check-problems
                    {:error  "The data doesn't have what this change removes"
                     :change {:retract #{[:dn/word-1 :rdfs/label "x"]}}})))
      "a change that can't be made")
  (is (= 1 (count (repository/check-problems {:refused :busy}))))
  (is (= 1 (count (repository/check-problems {:status 500 :body "x"})))
      "a site that gave no check"))

(deftest bad-files
  (let [file  "2026-12-08T0900-new.edn"
        fine  {:status 200 :body {:check {:conforms? true :results []}}}
        asked (atom 0)]
    (with-redefs [repository/post (fn [_ _] (swap! asked inc) fine)]
      (doseq [[what text] bad/not-change-files]
        (with-dir {file text}
          (fn [dir]
            (is (= [(str (io/file dir file) " isn't a change file")]
                   (:problems (repository/proposal dir (io/file dir file)
                                                   "a site")))
                what)
            (is (thrown-with-msg? clojure.lang.ExceptionInfo
                                  #"new\.edn isn't a change file"
                                  (repository/merged dir "2000-01-01"))
                "a build says which file it can't read"))))
      (doseq [[what text] bad/newer]
        (with-dir {(str "changes/" file) text}
          (fn [dir]
            (let [changes (io/file dir "changes")
                  newer   #"new\.edn: .* has a key .* doesn't know: :"]
              (is (re-find newer
                           (first (:problems (repository/proposal
                                               changes (io/file changes file)
                                               "a site"))))
                  what)
              (is (thrown-with-msg? clojure.lang.ExceptionInfo newer
                                    (repository/merged changes "2000-01-01"))
                  "the merged file isn't written without the key")
              (is (thrown-with-msg? clojure.lang.ExceptionInfo newer
                                    (repository/accept-files!
                                      changes (io/file dir "released"))))))))
      (is (zero? @asked) "the site isn't asked about them")
      (with-dir {}
        (fn [dir]
          (is (= ["The file isn't a change file."]
                 (:problems (repository/proposal dir (io/file dir file)
                                                 "a site")))
              "a file that isn't there")))))
  (is (:unreachable (repository/post "http://127.0.0.1:1/" "[]"))
      "a site that can't be reached")
  (is (:unreachable (repository/post "not an address" "[]")))
  (is (= ["The site gave no answer: x"]
         (repository/check-problems {:unreachable "x"}))))
