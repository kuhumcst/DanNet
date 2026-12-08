(ns dk.cst.dannet.change.repository-test
  "Tests for the jobs of the repository that holds the change files."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is]]
            [dk.cst.dannet.bad-files :as bad]
            [dk.cst.dannet.change :as change]
            [dk.cst.dannet.change.repository :as repository]
            [dk.cst.dannet.web.ui.edit.changes :as changes])
  (:import [java.nio.file Files]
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

(deftest merged-changes
  (with-dir {"b.edn" "[{:add #{[:dn/word-1 :rdfs/comment \"b\"]}}]"
             "a.edn" "[;; first\n {:add #{[:dn/word-1 :rdfs/comment \"a\"]}}]"}
    (fn [dir]
      (let [changes (repository/merged dir)]
        (is (= [{:add #{[:dn/word-1 :rdfs/comment "a"]}}
                {:add #{[:dn/word-1 :rdfs/comment "b"]}}]
               changes)
            "in the order of the file names")
        (repository/merge-file {:dir dir :out (io/file dir "merged.txt")})
        (is (= changes
               (change/read-edn (slurp (io/file dir "merged.txt"))))
            "and the one file has the same changes")))))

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
        (is (empty? (change/temporary-ids (repository/merged changes))))))))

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
            warning {:check {:results [{:severity :sh/Warning}]}}
            answers (atom [{:status 503 :retry-after 0}
                           {:status 200 :body warning}])
            site    (fn [url body]
                      (swap! asked conj (change/read-edn body))
                      (let [[answer] @answers]
                        (swap! answers rest)
                        answer))]
        (with-redefs [repository/post site]
          (is (= {:problems [] :changes 1 :merged 1 :warnings 1}
                 (repository/proposal
                   dir (io/file dir "2026-12-08T0900-new.edn") "a site"))
              "a file that only breaks a rule that warns")
          (is (= [{:base    [{:add #{[:dn/word-1 :rdfs/comment "a"]}}]
                   :changes [{:add #{[:dn/word-1 :rdfs/comment "b"]}}]}]
                 (distinct @asked))
              "the site is asked about the file on top of the others, and
              again when it is busy")
          (is (= 2 (count @asked)))
          (is (= ["The file isn't a change file."]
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
                    {:error  "The patterns of a change match 0 times"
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
            (is (= ["The file isn't a change file."]
                   (:problems (repository/proposal dir (io/file dir file)
                                                   "a site")))
                what)
            (is (thrown-with-msg? clojure.lang.ExceptionInfo
                                  #"new\.edn isn't a change file"
                                  (repository/merged dir))
                "a build says which file it can't read"))))
      (is (zero? @asked) "the site isn't asked about them")
      ;; the site says what is wrong with a change, so the job only has to
      ;; get the file there
      (doseq [[what text] (merge bad/malformed bad/odd)]
        (with-dir {file text}
          (fn [dir]
            (is (empty? (:problems (repository/proposal dir (io/file dir file)
                                                        "a site")))
                what))))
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
