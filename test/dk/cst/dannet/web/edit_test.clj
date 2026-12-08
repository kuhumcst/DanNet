(ns dk.cst.dannet.web.edit-test
  "Tests for the limits on the work that a route does on a change file."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is]]
            [taoensso.telemere :as t]
            [dk.cst.dannet.change :as change]
            [dk.cst.dannet.web.edit :as edit])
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
           (edit/limited (request (inc change/max-file-bytes)) file)))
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
    (is (= {:error "It matches 0 times" :change change}
           (throw! (ex-info "It matches 0 times" {:change change})))
        "a change that can't be made")
    ;; the failures are logged, which the test output can do without
    (t/with-min-level :fatal
      (do
        (is (= {:refused :failed} (throw! (IllegalStateException. "x")))
            "whatever else goes wrong is a refusal and never thrown")
        (is (= {:refused :failed} (throw! (StackOverflowError.))))))))
