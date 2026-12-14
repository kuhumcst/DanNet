(ns dk.cst.dannet.web.ui.edit.header-test
  "Tests for what the editor adds to the header of a page."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is]]
            [rum.core :as rum]
            [dk.cst.dannet.web.ui.edit.header :as header]))

(deftest editor-controls
  (let [html (fn [opts]
               (rum/render-static-markup (header/controls opts false)))]
    (is (str/includes? (html {:languages   ["en"]
                              :editor?     true
                              :show-editor true})
                       "edit-mode-switch")
        "a browser that shows the editor has the switch of edit mode")
    (is (= "" (html {:languages ["en"] :editor? true}))
        "and one that doesn't gets nothing in its header")))
