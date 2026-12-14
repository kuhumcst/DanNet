(ns dk.cst.dannet.web.ui.rdf-test
  "Tests for the small parts that the pages draw RDF data with."
  (:require [clojure.test :refer [deftest is]]
            [rum.core :as rum]
            [dk.cst.dannet.web.ui.rdf :as rdf]))

(deftest marker
  (is (= (str "<span role=\"img\" aria-label=\"udledt\" tabindex=\"0\""
              " class=\"marker\">∴</span>")
         (rum/render-static-markup (rdf/marker "∴" "udledt")))
      "the reason is the name of the symbol, which can take the focus")
  (is (= (str "<span role=\"img\" aria-label=\"låst\" tabindex=\"0\""
              " class=\"marker padlock\"></span>")
         (rum/render-static-markup (rdf/marker nil "låst" "padlock")))
      "a marker that is an icon has a class and no symbol"))
