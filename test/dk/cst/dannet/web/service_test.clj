(ns dk.cst.dannet.web.service-test
  "Tests for the routes and the interceptors that a site has."
  (:require [clojure.test :refer [deftest is]]
            [io.pedestal.http :as http]
            [io.pedestal.http.ring-middlewares :as middleware]
            [dk.cst.dannet.web.edit :as edit]
            [dk.cst.dannet.web.instance :as instance]
            [dk.cst.dannet.web.resources :as res]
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

(deftest place-of-the-cache-interceptor
  (let [names (map :name (::http/interceptors (service/->service-map {})))]
    (is (= [::middleware/not-modified ::res/cache]
           (filter #{::middleware/not-modified ::res/cache} names))
        "not-modified is around it, and so sees the ETag that it adds")))
