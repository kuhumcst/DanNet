(ns dk.cst.dannet.web.edit-test
  "Tests for the limits on the work that a route does on a change file."
  (:require [clojure.test :refer [deftest is]]
            [taoensso.telemere :as t]
            [dk.cst.dannet.change :as change]
            [dk.cst.dannet.web.edit :as edit])
  (:import [java.io ByteArrayInputStream]))

(defn- request
  "A Ring request with the `bytes` as its body."
  [bytes]
  {:body (ByteArrayInputStream. (byte-array bytes))})

(deftest limited-work
  (let [read (fn [text _] (change/read-file text))]
    (is (= {:changes []} (edit/limited (request (.getBytes "[]")) read)))
    (is (= {:refused :too-large}
           (edit/limited (request (inc change/max-file-bytes)) read)))
    (is (= {:refused :too-large}
           (edit/limited {:headers {"content-length" "99999999"}} read))
        "a body that says it is too large isn't read")
    (is (nil? (edit/limited (request [0xC3 0x28]) read))
        "bytes that aren't UTF-8 aren't a change file")
    (is (nil? (edit/limited {} read))
        "and neither is a request without a body")
    ;; the failures are logged, which the test output can do without
    (t/with-min-level :fatal
      (do
        (is (= {:refused :failed}
               (edit/limited (request [])
                             (fn [_ _] (throw (IllegalStateException. "x")))))
            "whatever else goes wrong is a refusal and never thrown")
        (is (= {:refused :failed}
               (edit/limited (request [])
                             (fn [_ _] (throw (StackOverflowError.))))))))))
