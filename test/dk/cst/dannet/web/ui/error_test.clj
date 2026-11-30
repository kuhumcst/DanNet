(ns dk.cst.dannet.web.ui.error-test
  "Tests for the message and the mark that an error or a warning is shown
  with."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [rum.core :as rum]
            [dk.cst.dannet.web.ui.error :as error]))

(deftest message
  (let [html #(rum/render-static-markup (apply error/message %&))]
    (is (= "<p class=\"message\">⚠️ Det gik galt.</p>"
           (html :error "Det gik galt."))
        "a message without details is a line")
    (is (= (str "<details class=\"message\">"
                "<summary>⚠️ Det gik galt.</summary>"
                "<pre class=\"message__details\">linje 1\nlinje 2</pre>"
                "</details>")
           (html :error "Det gik galt." "linje 1\nlinje 2"))
        "with details, it is a box that opens to show them")
    (is (str/starts-with? (html :warning "Pas på.")
                          "<p class=\"message message--warning\">")
        "a warning is marked as one")
    (is (str/includes? (html :error [:span {:lang "en"} "It failed."])
                       "⚠️ <span lang=\"en\">It failed.</span>")
        "the text can be content with markup of its own")))

(deftest marked
  (is (= (str "<span data-reason=\"Skal være et tal\" tabindex=\"0\""
              " class=\"marked\">"
              "tolv"
              "<span class=\"visually-hidden\">: Skal være et tal</span>"
              "</span>")
         (rum/render-static-markup (error/marked "tolv" "Skal være et tal")))
      "the reason is hidden text after the marked text, which can take the
      focus to show it"))
