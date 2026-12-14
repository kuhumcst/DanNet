(ns dk.cst.dannet.web.ui.page-test
  "Tests for the page types of the DanNet UI."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [rum.core :as rum]
            [dk.cst.dannet.web.ui.page :as page]))

(deftest editor-switch-of-the-privacy-page
  (let [html (fn [opts]
               (rum/render-static-markup
                 (page/markdown
                   (merge {:languages ["en"]
                           :document  "privacy"
                           :content   {"en" [:div [:h1 "Privacy policy"]]}}
                          opts))))]
    (is (str/includes? (html {:editor? true}) "type=\"checkbox\"")
        "the privacy page of a site with the editor has the checkbox")
    (is (not (re-find #"<input[^>]*checked" (html {:editor? true})))
        "which is unticked in a browser that doesn't show the editor")
    (is (re-find #"<input[^>]*checked"
                 (html {:editor? true :show-editor true}))
        "and ticked in one that does")
    (is (not (str/includes? (html {}) "checkbox"))
        "a site without the editor has no checkbox")
    (is (not (str/includes? (html {:editor? true :document "releases"})
                            "checkbox"))
        "and neither does another page")))
