(ns dk.cst.dannet.web.ui.sparql-test
  "Tests for the page of the SPARQL query editor."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [rum.core :as rum]
            [dk.cst.dannet.web.anomaly :as anomaly]
            [dk.cst.dannet.web.ui.sparql :as sparql]))

(deftest invalid-query
  (let [html    #(rum/render-static-markup (sparql/invalid-query %))
        invalid (anomaly/make :cognitect.anomalies/incorrect
                              :details " Encountered \"}\" at line 1. ")]
    (is (= "<div aria-live=\"polite\"></div>" (html ["da" "en" nil]))
        "a query that isn't known to be invalid has an empty live region")
    (reset! sparql/*invalid invalid)
    (try
      (is (str/includes? (html ["da" "en" nil])
                         "<summary>⚠️ Forespørgslen er ugyldig.</summary>")
          "a Danish reader gets the Danish message of the anomaly")
      (is (str/includes? (html ["en" nil "da"])
                         "<summary>⚠️ The query is invalid.</summary>"))
      (is (str/includes? (html ["da" "en" nil])
                         (str "<pre class=\"message__details\">"
                              "Encountered &quot;}&quot; at line 1.</pre>"))
          "the message opens to show what the parser said")
      (finally
        (reset! sparql/*invalid nil)))))
