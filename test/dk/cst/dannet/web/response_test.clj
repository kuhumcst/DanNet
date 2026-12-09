(ns dk.cst.dannet.web.response-test
  "Tests for what a page takes from the cookies of a request, and from
  whether its site has the editor."
  (:require [clojure.test :refer [deftest is]]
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
