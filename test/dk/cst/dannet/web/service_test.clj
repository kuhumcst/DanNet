(ns dk.cst.dannet.web.service-test
  "Tests for the routes that a site has."
  (:require [clojure.test :refer [deftest is]]
            [dk.cst.dannet.web.edit :as edit]
            [dk.cst.dannet.web.instance :as instance]
            [dk.cst.dannet.web.service :as service]))

(deftest editor-routes
  (let [route-names (fn [editor?]
                      (with-redefs [instance/editor? (constantly editor?)]
                        (set (map :route-name (:routes (service/routes))))))
        with        (route-names true)
        without     (route-names false)]
    (is (contains? with ::edit/load)
        "a site with the editor has its routes")
    (is (= #{"dk.cst.dannet.web.edit"} (set (map namespace (remove without with))))
        "and a site without it lacks them and nothing else")
    (is (contains? without ::edit/check)
        "but every site has the check")))
