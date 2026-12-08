(ns dk.cst.dannet.web.ui.edit.session-test
  "Tests for the pending work that the browser's storage keeps."
  (:require [clojure.test :refer [deftest is]]
            [dk.cst.dannet.web.ui.edit.session :as session]))

(def hund #rdf/langstring ["hund" "da"])

(def hunde #rdf/langstring ["hunde" "da"])

(def one #rdf/literal ["1" "http://www.w3.org/2001/XMLSchema#integer"])

(def work
  "Pending work with every kind of value: a language string, a typed
  literal, a blank node and a new entry."
  {:changes [{:retract #{[:dn/word-1 :rdfs/label hund]}
              :add     #{[:dn/word-1 :rdfs/label hunde]}}
             {:add #{['_form :lexinfo/number :lexinfo/plural]
                     [:dn/new-synset-1 :dns/sentiment '_new]
                     ['_new :marl/polarityValue one]}}]
   :nodes   {'_form {:subject  :dn/word-1
                     :property :ontolex/otherForm
                     :values   {:ontolex/writtenRep #{hunde}}}
             '_new  {:new? true}}
   :labels  {:dn/synset-2 #rdf/langstring ["{dyr_1§1}" "da"]}})

(deftest stored-work
  (is (= work (session/text->work (session/work->text work)))
      "the work reads back as it was written")
  (is (nil? (session/work->text (assoc work :changes [])))
      "work without changes isn't stored")
  (is (= work (session/work (assoc work :edit-mode true :check {})))
      "only the changes, the places and the labels are the work")
  (let [saved (assoc work :saved (:changes work))]
    (is (= saved (session/text->work (session/work->text saved)))
        "with the changes that were last saved as a file")))

(deftest saved-changes
  (let [saved  (assoc work :saved (:changes work))
        edited (update saved :changes conj {:add #{[:dn/word-1 :rdfs/comment
                                                    "x"]}})]
    (is (not (session/saved? work))
        "changes that were never saved")
    (is (session/saved? saved))
    (is (not (session/saved? edited))
        "an edit after the file was saved")
    (is (session/saved? (update edited :changes pop))
        "and that edit undone again")))

(deftest unusable-texts
  (is (nil? (session/text->work "{:changes [{:add #{[:dn/x"))
      "a text that isn't EDN")
  (is (nil? (session/text->work "[1 2]"))
      "EDN that isn't a map")
  (is (nil? (session/text->work (pr-str work)))
      "a text without a version")
  (is (nil? (session/text->work (pr-str (assoc work :version 0))))
      "a text of another version"))

(deftest taking-up-work
  (let [session {:languages ["da"]
                 :changes   [{:add #{[:dn/word-2 :rdfs/label "x"]}}]
                 :nodes     {'_a {:new? true}}
                 :labels    {}
                 :check     {:results []}}]
    (is (= (assoc work :languages ["da"] :saved nil)
           (session/with-work (assoc session :saved (:changes session)) work))
        "the stored work replaces the work of the session and its check")
    (is (= {:languages ["da"] :changes [] :nodes {} :labels {} :saved nil}
           (session/with-work session nil))
        "and nothing stored leaves no work")))
