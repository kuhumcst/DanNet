(ns dk.cst.dannet.web.response-test
  "Tests for what a response takes from the cookies of its request and from
  whether its site has the editor: the preferences of a page, and how a
  browser may reuse the response."
  (:require [clojure.test :refer [deftest is]]
            [dk.cst.dannet.shared :as shared]
            [dk.cst.dannet.web.instance :as instance]
            [dk.cst.dannet.web.response :as resp]))

(deftest edit-mode-preference
  (let [edit-mode #(:edit-mode (resp/with-cookies {:cookies %} {}))
        on        {"edit-mode" {:value "true"}}]
    (with-redefs [instance/editor? (constantly true)]
      (is (true? (edit-mode on)) "the cookie turns edit mode on")
      (is (not (edit-mode {"edit-mode" {:value "false"}})))
      (is (not (edit-mode {})) "off without the cookie"))
    (with-redefs [instance/editor? (constantly false)]
      (is (not (edit-mode on))
          "the cookie doesn't count on a site without the editor"))))

(deftest editor-of-a-page
  (let [prefs (fn [editor?]
                (with-redefs [instance/editor? (constantly editor?)]
                  (:prefs (resp/->page {:cookies {}} {} {:page :entity}))))]
    (is (true? (:editor? (prefs true)))
        "a page says whether its site has the editor")
    (is (false? (:editor? (prefs false)))))
  (is (some #{"edit"} (resp/stylesheets true))
      "and only such a page loads the styles of the editor")
  (is (not-any? #{"edit"} (resp/stylesheets false))))

(deftest cache-control-of-a-response
  (let [editing {:cookies {"edit-mode" {:value "true"}}}
        file    {:headers {"Last-Modified" "Thu, 12 Nov 2026 08:11:36 GMT"}}]
    (with-redefs [instance/editor? (constantly true)]
      (is (= "private, max-age=86400" (resp/cache-control {} {}))
          "a browser may reuse a response for a day")
      (is (= "no-cache" (resp/cache-control editing {}))
          "but in edit mode it asks before each reuse")
      (with-redefs [shared/development? false]
        (is (= "private, max-age=86400" (resp/cache-control editing file))
            "a file may be reused for a day too, also in edit mode"))
      (with-redefs [shared/development? true]
        (is (= "no-cache" (resp/cache-control {} file))
            "and in development the browser asks about a file each time")))
    (with-redefs [instance/editor? (constantly false)]
      (is (= "private, max-age=86400" (resp/cache-control editing {}))
          "the cookie doesn't count on a site without the editor"))))

(deftest weak-etags
  (is (re-matches #"W/\"[0-9a-f]{40}\"" (resp/weak-etag "hund"))
      "an ETag is a hash of the body, marked as weak")
  (is (= (resp/weak-etag "hund") (resp/weak-etag (.getBytes "hund" "UTF-8")))
      "the same for a string and for its bytes")
  (is (not= (resp/weak-etag "hund") (resp/weak-etag "hunde"))
      "and another body has another one"))
