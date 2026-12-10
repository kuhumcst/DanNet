(ns dk.cst.dannet.web.resources-test
  "Tests for the interceptors of the site that aren't bound to one route."
  (:require [clojure.java.io :as io]
            [clojure.test :refer [deftest is testing]]
            [io.pedestal.http.ring-middlewares :as middleware]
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
    (testing "the response to a GET gets the Cache-Control of the option"
      (is (= "no-cache" (header (leave request page) "Cache-Control"))))

    (testing "and an ETag that is made from its body, a string or bytes"
      (let [etag  (header (leave request page) "ETag")
            bytes (assoc page :body (.getBytes "<p>hund</p>" "UTF-8"))
            other (assoc page :body "<p>kat</p>")]
        (is (= (resp/weak-etag "<p>hund</p>") etag))
        (is (= etag (header (leave request bytes) "ETag")))
        (is (not= etag (header (leave request other) "ETag")))))

    (testing "a HEAD gets the Cache-Control, but has no body for an ETag"
      (let [response (leave (assoc request :request-method :head)
                            (dissoc page :body))]
        (is (= "no-cache" (header response "Cache-Control")))
        (is (nil? (header response "ETag")))))

    (testing "a file isn't read for an ETag, since it has a Last-Modified"
      (let [file     {:status  200
                      :headers {"Last-Modified" "Thu, 12 Nov 2026 08:11:36 GMT"}
                      :body    (io/file "deps.edn")}
            response (leave request file)]
        (is (= "no-cache" (header response "Cache-Control")))
        (is (nil? (header response "ETag")))))

    (testing "a route that has set a Cache-Control keeps it, with no ETag"
      (let [response (leave request (assoc-in page [:headers "Cache-Control"]
                                              "no-store"))]
        (is (= "no-store" (header response "Cache-Control")))
        (is (nil? (header response "ETag")))))

    (testing "an option that returns nil adds nothing"
      (let [none (res/->cache-ic {:cache-control (constantly nil)})]
        (is (= page (:response ((:leave none) {:request  request
                                                :response page}))))))

    (testing "an error, a redirect and the response to a POST stay as they are"
      (let [missing  (assoc page :status 404)
            redirect {:status 303 :headers {"Location" "/dannet"}}]
        (is (= missing (leave request missing)))
        (is (= redirect (leave request redirect)))
        (is (= page (leave (assoc request :request-method :post) page)))))

    (testing "a browser that sends the ETag back gets a 304 from not-modified"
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
        (is (= etag (header again "ETag")) "and the same headers")
        (is (= 200 (:status stale)) "but another ETag gets the page")))))
