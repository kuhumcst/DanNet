(ns dk.cst.dannet.web.ui.edit.session-test
  "Tests for the pending work that the browser's storage keeps."
  (:require [clojure.test :refer [deftest is]]
            [dk.cst.dannet.bad-files :as bad]
            [dk.cst.dannet.change :as change]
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
  (let [saved (assoc work :saved (:changes work) :saved-as "x-changes.edn"
                          :on-github? true)]
    (is (= saved (session/text->work (session/work->text saved)))
        (str "with the changes that were last saved as a file, its name and "
             "whether it was opened on GitHub"))))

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

(deftest merged-file
  (let [file   "2026-12-07T1015-changes.edn"
        saved  (assoc work :saved (:changes work) :saved-as file)
        files  [{:name "2026-12-01T0900-other.edn" :changes 3}
                {:name file :changes 2}]
        edit   {:add #{[:dn/word-1 :rdfs/comment "x"]}}
        merged #(session/merged-file % files)]
    (is (= file (merged saved))
        "the file that the pending changes were saved as is merged")
    (is (nil? (session/merged-file saved (pop files)))
        "the file isn't among the merged ones")
    (is (nil? (merged work))
        "changes that were never saved as a file")
    (is (= file (merged (update saved :changes conj edit)))
        "an edit after the file was saved leaves its changes pending")
    (is (nil? (merged (assoc saved :changes [edit])))
        "none of the changes of the file is pending any more")
    (is (nil? (merged (assoc saved :changes [])))
        "nothing is pending")))

(deftest unusable-texts
  (is (nil? (session/text->work "{:changes [{:add #{[:dn/x"))
      "a text that isn't EDN")
  (is (nil? (session/text->work "[1 2]"))
      "EDN that isn't a map")
  (is (nil? (session/text->work (pr-str work)))
      "a text without a version")
  (is (nil? (session/text->work (pr-str (assoc work :version 0))))
      "a text of another version")
  (doseq [[what text] bad/not-change-files]
    (is (nil? (session/text->work
                (str "{:version " session/version " :changes " text "}")))
        what))
  (doseq [stored [{:changes 5}
                  {:changes [5]}
                  {:changes [{:add 5}]}
                  {:changes (:changes work) :nodes 5}
                  {:changes (:changes work) :labels 5}
                  {:changes (:changes work) :saved-as 5}]]
    (is (nil? (session/text->work
                (pr-str (assoc stored :version session/version))))
        (pr-str stored))))

(deftest usable-work
  (let [usable? #(session/usable? {:changes [%] :nodes (:nodes work)})
        s       "<https://example.org/x>"]
    (is (session/usable? work))
    (is (not (usable? {:add #{[s :rdfs/label "x"]}}))
        "an IRI without a prefix as a subject")
    (is (not (usable? {:add #{[:dn/word-1 s "x"]}}))
        "as a property")
    (is (not (usable? {:unreference #{s}}))
        "as a resource to unreference")
    (is (usable? {:add #{[:dn/word-1 :rdfs/seeAlso s]}})
        "but an object can be one")
    (is (not (usable? {:add #{['_other :rdfs/label "x"]}}))
        "a blank node without a place")
    (is (not (usable? {:add [[:dn/word-1 :rdfs/label "x"]]}))
        "triples that aren't in a set")))

(deftest storable-work
  (is (session/storable? work))
  (is (session/storable? {:changes []}))
  (is (not (session/storable?
             {:changes [{:add #{[:dn/word-1 :dns/x (Object.)]}}]}))
      "a value that the text can't hold")
  (doseq [[what text] bad/odd
          :let [changes (:changes (change/read-file text))]]
    (is (boolean? (session/storable? {:changes changes})) what)))

(deftest taking-up-work
  (let [session {:languages ["da"]
                 :changes   [{:add #{[:dn/word-2 :rdfs/label "x"]}}]
                 :nodes     {'_a {:new? true}}
                 :labels    {}
                 :check     {:results []}}]
    (is (= (assoc work :languages ["da"] :saved nil :saved-as nil
                       :on-github? nil)
           (session/with-work (assoc session
                                :saved (:changes session)
                                :saved-as "x-changes.edn"
                                :on-github? true)
                              work))
        "the stored work replaces the work of the session and its check")
    (is (= {:languages ["da"] :changes [] :nodes {} :labels {}
            :saved     nil    :saved-as nil   :on-github? nil}
           (session/with-work session nil))
        "and nothing stored leaves no work")))
