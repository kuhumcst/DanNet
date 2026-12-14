(ns dk.cst.dannet.web.resources-test
  "Tests for the interceptors that apply to every route of the site, and
  for the view that a route reads."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [io.pedestal.http.ring-middlewares :as middleware]
            [dk.cst.dannet.web.instance :as instance]
            [dk.cst.dannet.web.resources :as res]
            [dk.cst.dannet.web.response :as resp]))

(deftest cache-interceptor
  (let [cache   (res/->cache-ic {:cache-control (constantly "no-cache")})
        leave   (fn [request response]
                  (:response ((:leave cache) {:request  request
                                              :response response})))
        header  (fn [response k]
                  (get-in response [:headers k]))
        request {:request-method :get
                 :uri            "/dannet/data/synset-3047"}
        page    {:status  200
                 :headers {"Content-Type" "text/html"}
                 :body    "<p>hund</p>"}]
    (testing "a GET response gets the value that :cache-control returns"
      (is (= "no-cache" (header (leave request page) "Cache-Control"))))

    (testing "and an ETag based on its body, whether a string or bytes"
      (let [etag  (header (leave request page) "ETag")
            bytes (assoc page :body (.getBytes "<p>hund</p>" "UTF-8"))
            other (assoc page :body "<p>kat</p>")]
        (is (= (resp/weak-etag "<p>hund</p>") etag))
        (is (= etag (header (leave request bytes) "ETag")))
        (is (not= etag (header (leave request other) "ETag")))))

    (testing "a HEAD response gets Cache-Control, but no ETag without a body"
      (let [response (leave (assoc request :request-method :head)
                            (dissoc page :body))]
        (is (= "no-cache" (header response "Cache-Control")))
        (is (nil? (header response "ETag")))))

    (testing "a file response gets no ETag, since it has Last-Modified"
      (let [file     {:status  200
                      :headers {"Last-Modified" "Thu, 12 Nov 2026 08:11:36 GMT"}
                      :body    (io/file "deps.edn")}
            response (leave request file)]
        (is (= "no-cache" (header response "Cache-Control")))
        (is (nil? (header response "ETag")))))

    (testing "a response that already has Cache-Control is left unchanged"
      (let [response (leave request (assoc-in page [:headers "Cache-Control"]
                                              "no-store"))]
        (is (= "no-store" (header response "Cache-Control")))
        (is (nil? (header response "ETag")))))

    (testing "nothing is added when :cache-control returns nil"
      (let [none (res/->cache-ic {:cache-control (constantly nil)})]
        (is (= page (:response ((:leave none) {:request  request
                                                :response page}))))))

    (testing "errors, redirects and POST responses are left unchanged"
      (let [missing  (assoc page :status 404)
            redirect {:status 303 :headers {"Location" "/dannet"}}]
        (is (= missing (leave request missing)))
        (is (= redirect (leave request redirect)))
        (is (= page (leave (assoc request :request-method :post) page)))))

    (testing "a request with the ETag in If-None-Match gets a 304"
      (let [not-modified (:leave (middleware/not-modified))
            ask          (fn [request]
                           (-> {:request request :response page}
                               ((:leave cache))
                               (not-modified)
                               :response))
            etag         (header (ask request) "ETag")
            again        (ask (assoc request :headers {"if-none-match" etag}))
            stale        (ask (assoc request
                                :headers {"if-none-match" "W/\"old\""}))]
        (is (= 200 (:status (ask request))))
        (is (= 304 (:status again)))
        (is (nil? (:body again)) "with no body")
        (is (= etag (header again "ETag")) "and the same ETag")
        (is (= 200 (:status stale))
            "but a different ETag gets the full response")))))

(deftest cache-interceptor-with-etag
  (let [data    (atom 1)
        cache   (res/->cache-ic {:cache-control (constantly "no-cache")
                                 :etag          (fn [request]
                                                  (str "W/\"" @data "\""))
                                 :vary          ["Accept" "Cookie"]})
        enter   (:enter cache)
        leave   (:leave cache)
        etag    (fn [ctx]
                  (get-in ctx [:response :headers "ETag"]))
        request {:request-method :get
                 :uri            "/dannet/data/synset-3047"}
        page    {:status 200 :headers {} :body "<p>hund</p>"}
        sending (fn [etag]
                  (assoc request :headers {"if-none-match" etag}))]
    (testing "a response gets the ETag that :etag returned for its request"
      (is (= "W/\"1\"" (-> (enter {:request request})
                           (assoc :response page)
                           (leave)
                           (etag)))))

    (testing "a request with that ETag gets a 304 before any route runs"
      (is (= {:status  304
              :headers {"ETag"          "W/\"1\""
                        "Cache-Control" "no-cache"
                        "Vary"          "Accept, Cookie"}}
             (:response (enter {:request (sending "W/\"1\"")})))
          "which includes a Vary header built from :vary"))

    (testing "a request with a different ETag continues to its route"
      (is (nil? (:response (enter {:request (sending "W/\"0\"")})))))

    (testing "only GET requests can get the early 304"
      (let [post (assoc (sending "W/\"1\"") :request-method :post)]
        (is (nil? (:response (enter {:request post}))))))

    (testing "a response keeps its ETag if the data changes during the request"
      (let [ctx  (enter {:request request})
            _    (reset! data 2)
            made (etag (leave (assoc ctx :response page)))]
        (is (= "W/\"1\"" made) "so it has the ETag of the old data")
        (is (nil? (:response (enter {:request (sending made)}))))))

    (testing "without :etag, the interceptor has no enter stage"
      (is (nil? (:enter (res/->cache-ic
                          {:cache-control (constantly "no-cache")})))))

    (testing ":etag requires :vary"
      (is (thrown? AssertionError
                   (res/->cache-ic {:cache-control (constantly "no-cache")
                                    :etag          (constantly "W/\"1\"")}))))))

(deftest etag-of-a-request
  (let [request {:uri          "/dannet/data/synset-3047"
                 :query-string "lang=da"
                 :headers      {"accept"     "text/html"
                                "cookie"     "edit-mode=true"
                                "user-agent" "Firefox"}}
        etag    (res/etag request)]
    (is (= etag (res/etag request))
        "the same request always gets the same ETag")
    (is (= etag (res/etag (assoc-in request [:headers "user-agent"] "Chrome")))
        "also when a header outside vary changes")
    (doseq [other [(assoc request :uri "/dannet/data/synset-3048")
                   (assoc request :query-string "lang=en")
                   (assoc-in request [:headers "accept"] "text/turtle")
                   (assoc-in request [:headers "accept-language"] "da")
                   (update request :headers dissoc "cookie")]]
      (is (not= etag (res/etag other))
          "a different URL, query, format, language or cookie changes it"))
    (with-redefs [instance/generation (atom (inc @instance/generation))]
      (is (not= etag (res/etag request))
          "and so does a new generation of the site's data"))))

(deftest view-of-a-request
  (let [release {:db (delay :release)}
        merged  {:db (delay :merged)}
        view    (fn [editor? cookies]
                  (with-redefs [instance/editor?      (constantly editor?)
                                instance/release-view (constantly release)
                                instance/editor-view  (constantly merged)]
                    (:view ((:enter res/view-ic)
                            {:request {:cookies cookies}}))))
        on      {"show-editor" {:value "true"}
                 "edit-mode"   {:value "true"}}]
    (is (identical? release (view true {}))
        "a reader gets the release")
    (is (identical? merged (view true on))
        "and a browser in edit mode gets the merged changes on top")
    (is (identical? release (view false on))
        "but not on a site without the editor")))

(deftest routes-read-the-view-of-their-request
  (let [view {:autocomplete (fn [s] [(str s "d")])
              :synset-rels  (delay {:wn/hypernym {}})}]
    (is (= {:autocompletions ["hund"]}
           (:content ((:enter res/autocomplete-ic)
                      {:request {:query-params {:s "Hun"}} :view view}))))
    (is (= {:wn/hypernym {}}
           (get-in ((:enter res/relations-ic) {:request {} :view view})
                   [:content :relations])))))

(deftest downloads-that-do-not-exist
  (let [schema (nth res/schema-download-route 2)
        export (nth res/export-route 2)]
    (is (= "attachment; filename=\"dannet-schema.ttl\""
           (get-in (schema {:path-params {:prefix "dns"}})
                   [:headers "Content-Disposition"]))
        "a bundled schema is returned as a file")
    (testing "a handler returns nil, which Pedestal turns into a 404, for"
      (is (nil? (schema {:path-params {:prefix "nosuch"}}))
          "an unknown schema prefix")
      (is (nil? (schema {:path-params {:prefix "dn"}}))
          "a prefix whose schema isn't bundled as a file")
      (is (nil? (export {:path-params {:type "rdf" :prefix "nosuch"}}))
          "an unknown export prefix")
      (is (nil? (export {:path-params {:type "nosuch" :prefix "dn"}}))
          "an unknown export type")
      (is (nil? (export {:path-params  {:type "rdf" :prefix "dn"}
                         :query-params {:variant "nosuch"}}))
          "an unknown variant of an export"))))
