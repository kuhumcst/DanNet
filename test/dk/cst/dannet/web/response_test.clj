(ns dk.cst.dannet.web.response-test
  "Tests for the parts of a response that depend on cookies and on whether
  the site has the editor: page preferences and cache headers."
  (:require [clojure.test :refer [deftest is]]
            [dk.cst.dannet.shared :as shared]
            [dk.cst.dannet.web.instance :as instance]
            [dk.cst.dannet.web.response :as resp]))

(deftest editor-of-a-browser
  (let [shown #(:show-editor (resp/with-cookies {:cookies %} {}))
        on    {"show-editor" {:value "true"}}]
    (with-redefs [instance/editor? (constantly true)]
      (is (true? (shown on)) "the cookie turns the editor on for a browser")
      (is (false? (shown {"show-editor" {:value "false"}})))
      (is (false? (shown {}))
          "and a browser without the cookie doesn't show it"))
    (with-redefs [instance/editor? (constantly false)]
      (is (false? (shown on))
          "and the cookie is ignored on a site without the editor"))))

(deftest edit-mode-preference
  (let [edit-mode #(:edit-mode (resp/with-cookies {:cookies %} {}))
        shown     {"show-editor" {:value "true"}}
        on        (assoc shown "edit-mode" {:value "true"})]
    (with-redefs [instance/editor? (constantly true)]
      (is (true? (edit-mode on)) "the cookie turns edit mode on")
      (is (not (edit-mode (assoc shown "edit-mode" {:value "false"}))))
      (is (not (edit-mode shown)) "off without the cookie")
      (is (not (edit-mode {"edit-mode" {:value "true"}}))
          "and in a browser that doesn't show the editor"))
    (with-redefs [instance/editor? (constantly false)]
      (is (not (edit-mode on))
          "the edit-mode cookie is ignored on a site without the editor"))))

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
  (let [editing {:cookies {"show-editor" {:value "true"}
                           "edit-mode"   {:value "true"}}}
        file    {:headers {"Last-Modified" "Thu, 12 Nov 2026 08:11:36 GMT"}}]
    (with-redefs [instance/editor? (constantly true)]
      (is (= "private, max-age=86400" (resp/cache-control {} {}))
          "responses can be cached for a day")
      (is (= "no-cache" (resp/cache-control editing {}))
          "but edit mode uses no-cache")
      (with-redefs [shared/development? false]
        (is (= "private, max-age=86400" (resp/cache-control editing file))
            "files can be cached for a day, also in edit mode"))
      (with-redefs [shared/development? true]
        (is (= "no-cache" (resp/cache-control {} file))
            "but files use no-cache in development")))
    (with-redefs [instance/editor? (constantly false)]
      (is (= "private, max-age=86400" (resp/cache-control editing {}))
          "the edit-mode cookie is ignored on a site without the editor"))))

(deftest weak-etags
  (is (re-matches #"W/\"[0-9a-f]{40}\"" (resp/weak-etag "hund"))
      "the result is a weak ETag that contains a SHA-1 hash")
  (is (= (resp/weak-etag "hund") (resp/weak-etag (.getBytes "hund" "UTF-8")))
      "a string and its bytes get the same ETag")
  (is (not= (resp/weak-etag "hund") (resp/weak-etag "hunde"))
      "and different content gets a different ETag"))
