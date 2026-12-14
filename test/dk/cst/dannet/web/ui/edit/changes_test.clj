(ns dk.cst.dannet.web.ui.edit.changes-test
  "Tests for the list of the pending changes as data: which sections it has,
  which rows each of them has, what a check says and the text that is
  submitted."
  (:require [clojure.string :as str]
            [clojure.test :refer [deftest is testing]]
            [rum.core :as rum]
            [dk.cst.theophrastus :as theo]
            [dk.cst.dannet.bad-files :as bad]
            [dk.cst.dannet.change :as change]
            [dk.cst.dannet.db.shapes :as shapes]
            [dk.cst.dannet.prefix :as prefix]
            [dk.cst.dannet.test-util :as util]
            [dk.cst.dannet.web.ui.edit.changes :as changes]
            [dk.cst.dannet.web.ui.edit.session :as session]))

(def ^:private hund #rdf/langstring ["hund" "da"])
(def ^:private hunde #rdf/langstring ["hunde" "da"])

(deftest sections
  (let [nodes   {'_b1 {:subject  :dn/word-1
                       :property :ontolex/canonicalForm}}
        pending (-> []
                    (change/retract [:dn/synset-1 :wn/lexfile "noun.animal"])
                    (change/replace ['_b1 :ontolex/writtenRep hund]
                                    ['_b1 :ontolex/writtenRep hunde])
                    (change/add [:dn/synset-1 :wn/hypernym :dn/synset-2])
                    (change/add [:dn/word-1 :wn/partOfSpeech :wn/noun]))]
    (is (= [:dn/synset-1 :dn/word-1]
           (map :resource (changes/sections pending nodes)))
        "the resources in the order of their first change, with a blank node
        under the resource that holds it")
    (is (= [{:subject  :dn/synset-1
             :property :wn/hypernym
             :fields   [{:property :wn/hypernym
                         :value    :dn/synset-2
                         :status   :added}]}
            {:subject  :dn/synset-1
             :property :wn/lexfile
             :fields   [{:property :wn/lexfile
                         :value    "noun.animal"
                         :status   :retracted}]}]
           (:rows (first (changes/sections pending nodes))))
        "a row for each property that is changed, with its values as fields")
    (is (= [{:subject  '_b1
             :holder   :ontolex/canonicalForm
             :property :ontolex/writtenRep
             :fields   [{:property :ontolex/writtenRep
                         :value    hunde
                         :status   :edited
                         :original hund}]}
            {:subject  :dn/word-1
             :property :wn/partOfSpeech
             :fields   [{:property :wn/partOfSpeech
                         :value    :wn/noun
                         :status   :added}]}]
           (:rows (second (changes/sections pending nodes))))
        "the row of a blank node names the property that holds the node, and
        a value that replaces another has the one that it replaces")
    (let [nodes   (assoc nodes
                    '_b2 {:subject  :dn/word-1
                          :property :ontolex/otherForm
                          :values   {:ontolex/writtenRep #{hund}}}
                    '_new1 {:subject  :dn/word-1
                            :property :ontolex/otherForm
                            :new?     true})
          pending (-> []
                      (change/retract-node '_b2 (get nodes '_b2))
                      (change/add [:dn/word-1 :ontolex/otherForm '_new1])
                      (change/add ['_new1 :ontolex/writtenRep hunde]))
          row     (fn [status v]
                    [{:subject  (if (= status :added) '_new1 '_b2)
                      :property :ontolex/writtenRep
                      :fields   [{:property :ontolex/writtenRep
                                  :value    v
                                  :status   status}]}])]
      (is (= [{:resource :dn/word-1
               :rows     [{:subject  :dn/word-1
                           :property :ontolex/otherForm
                           :fields   [{:property :ontolex/otherForm
                                       :value    '_b2
                                       :status   :retracted
                                       :rows     (row :retracted hund)}
                                      {:property :ontolex/otherForm
                                       :value    '_new1
                                       :status   :added
                                       :rows     (row :added hunde)}]}]}]
             (changes/sections pending nodes))
          "a blank node that is added or removed has its rows in its field"))
    (is (empty? (changes/sections [] nodes)))
    (is (empty? (changes/sections
                  (-> []
                      (change/add [:dn/word-1 :wn/partOfSpeech :wn/noun])
                      (change/retract [:dn/word-1 :wn/partOfSpeech :wn/noun]))
                  nodes))
        "changes that cancel each other out leave no entry")))

(deftest problems
  (let [form    {:focus-node :dn/word-1 :path :ontolex/canonicalForm}
        pos     {:focus-node :dn/word-1 :path :wn/partOfSpeech}
        cycle   {:focus-node :dn/word-1 :path nil}
        other   {:focus-node :dn/synset-1 :path :wn/partOfSpeech}
        results [form pos cycle other]
        rows    [{:subject  '_b1
                  :holder   :ontolex/canonicalForm
                  :property :ontolex/writtenRep}
                 {:subject :dn/word-1 :property :wn/partOfSpeech}]]
    (is (= [form] (changes/row-problems results :dn/word-1 (first rows)))
        "a result about a blank node has the property that holds the node")
    (is (= [pos] (changes/row-problems results :dn/word-1 (second rows)))
        "a result about a row has its property, and its resource")
    (is (= [cycle] (changes/section-problems results :dn/word-1 rows))
        "a result about no row is about the resource")
    (is (= {:dn/synset-1 [other]}
           (changes/other-problems results
                                   [{:resource :dn/word-1 :rows rows}]))
        "a result about a resource without changes is listed by that one")
    (is (empty? (changes/other-problems results [{:resource :dn/word-1}
                                                 {:resource :dn/synset-1}])))))

(deftest problem-details
  (is (= (str "Regel: dns:EditorialWordShape-partOfSpeech\n"
              "Egenskab: wn:partOfSpeech\n"
              "Værdi: wn:adverb")
         (changes/problem-details
           ["da" "en"]
           {:source-shape :dns/EditorialWordShape-partOfSpeech
            :path         :wn/partOfSpeech
            :value        :wn/adverb}))
      "the rule, the property and the value of a result")
  (is (= "Rule: dns:EditorialWordLemmaShape-writtenRep\nValue: \"kø ter\"@da"
         (changes/problem-details
           ["en" nil "da"]
           {:source-shape :dns/EditorialWordLemmaShape-writtenRep
            :value        #rdf/langstring ["kø ter" "da"]}))
      "a text has its language, and a missing fact has no line")
  (is (= "Egenskab: ontolex:canonicalForm/ontolex:writtenRep"
         (changes/problem-details
           ["da" "en"]
           {:path (str "<http://www.w3.org/ns/lemon/ontolex#canonicalForm>/"
                       "<http://www.w3.org/ns/lemon/ontolex#writtenRep>")}))
      "a longer path has prefixed names for its IRIs"))

(deftest check-summaries
  (let [summary #(#'changes/check-summary ["en"] %)
        error   {:severity :sh/Violation}
        warning {:severity :sh/Warning}]
    (is (nil? (summary nil))
        "nothing is said before the first check")
    (is (= "Checking the changes …" (summary {:running? true})))
    (is (= "The changes couldn't be checked." (summary {:failed? true}))
        "a check that the server didn't answer")
    (is (= "A change can't be made to the data as it is."
           (summary {:error "no match"}))
        "a change that doesn't match the data")
    (is (= "No problems found." (summary {:results []})))
    (is (= "1 error and 2 warnings."
           (summary {:results [error warning warning]}))
        "the results are counted by their severity")
    (is (= "2 errors and 1 warning."
           (summary {:results [error error warning]})))
    (is (= "1 fejl og 1 advarsel."
           (#'changes/check-summary ["da"] {:results [error warning]})))))

(deftest severities
  (let [severity #'changes/severity
        error    {:severity :sh/Violation}
        warning  {:severity :sh/Warning}]
    (is (every? (comp nil? severity)
                [nil {:running? true} {:loading? true} {:loaded 2}
                 {:results []}])
        "what went well is shown plainly")
    (is (= :warning (severity {:refused :busy}))
        "a server without the time is only a reason to try again")
    (is (every? (comp #{:error} severity)
                [{:refused :too-large} {:refused :failed} {:failed? true}
                 {:unusable? true} {:error "no match" :change {}}]))
    (is (= :warning (severity {:results [warning]})))
    (is (= :error (severity {:results [warning error]}))
        "one error among the results of a check is enough")))

(deftest file-names
  (is (= "2026-12-07T1015-changes.edn"
         (changes/file-name "2026-12-07T10:15:30.123Z"))
      "the time to the minute, without what a file name can't have"))

(deftest pull-requests
  (let [repository "https://github.com/o/r"
        name       "2026-12-07T1015-changes.edn"
        url        #(changes/pull-request-url repository name %)
        html       (fn [m]
                     (rum/render-static-markup
                       (changes/controls (merge {:languages ["da" "en"]} m)
                                         true)))
        long-text  (apply str (repeat 4000 "x"))
        change     (fn [comment]
                     {:add #{[:dn/word-1 :rdfs/comment comment]}})
        small      {:repository repository :changes [(change "x")]}
        large      (assoc small :changes [(change long-text)])]
    (testing "the URL of GitHub's page for a new file"
      (is (= (str repository "/new/main?filename=changes/" name
                  "&value=%5B%7B%3Aadd%20%23%7B%22r%C3%B8d%22%7D%7D%5D")
             (url "[{:add #{\"rød\"}}]"))
          "with the name and the text of the change file filled in")
      (is (nil? (url long-text))
          "a text that makes the URL too long has none"))
    (testing "the link that starts a pull request"
      (is (re-find (re-pattern (str "<a[^>]*href=\"" repository "/new/main\\?"
                                    "[^>]*>Opret pull request</a>"))
                   (html small)))
      (is (not (str/includes? (html (dissoc small :repository)) "pull request"))
          "a site without a repository on GitHub has none"))
    (testing "changes that are too large for the link"
      (is (not (str/includes? (html large) "Opret pull request")))
      (is (str/includes? (html large)
                         (str "href=\"" repository "/upload/main/changes\""))
          "get a link to GitHub's page for uploading the saved file"))))

(deftest submission
  (let [db      (util/ttl->dataset "
@prefix dn: <https://wordnet.dk/dannet/data/> .
@prefix ontolex: <http://www.w3.org/ns/lemon/ontolex#> .
dn:word-1 ontolex:canonicalForm [ ontolex:writtenRep \"hund\"@da ] .")
        dn      (theo/named-graph db prefix/dn-graph)
        [[_ _ form]] (theo/triples dn '[:dn/word-1 :ontolex/canonicalForm _])
        nodes   {form {:subject  :dn/word-1
                       :property :ontolex/canonicalForm
                       :values   {:ontolex/writtenRep #{hund}}}}
        pending (-> []
                    (change/replace [form :ontolex/writtenRep hund]
                                    [form :ontolex/writtenRep hunde])
                    (change/add [:dn/word-1 :wn/partOfSpeech :wn/noun]))
        text    (change/submission pending nodes)
        read    (change/try-read text)]
    (is (= (change/locate-nodes pending nodes) read)
        "the text reads back as the changes with their blank nodes located")
    (is (= (str "[{:where   [[:dn/word-1 :ontolex/canonicalForm ?node]]\n"
                "  :retract #{[?node :ontolex/writtenRep"
                " #rdf/langstring [\"hund\" \"da\"]]}\n"
                "  :add     #{[?node :ontolex/writtenRep"
                " #rdf/langstring [\"hunde\" \"da\"]]}}\n"
                " {:add #{[:dn/word-1 :wn/partOfSpeech :wn/noun]}}]")
           text)
        "each key of a change is on a line of its own")
    (is (:conforms? (shapes/validate-changes db read))
        "and the changes can be made to the data that they were made on")
    (let [nodes   (assoc nodes '_new1 {:subject  :dn/word-1
                                       :property :ontolex/otherForm
                                       :new?     true})
          pending (-> []
                      (change/add [:dn/word-1 :ontolex/otherForm '_new1])
                      (change/add ['_new1 :ontolex/writtenRep hunde])
                      (change/retract-node form (get nodes form)))
          text    (change/submission pending nodes)]
      (is (= (str "[{:add #{[:dn/word-1 :ontolex/otherForm _new1]"
                  " [_new1 :ontolex/writtenRep"
                  " #rdf/langstring [\"hunde\" \"da\"]]}}\n"
                  " {:where   [[:dn/word-1 :ontolex/canonicalForm ?node]]\n"
                  "  :retract #{[:dn/word-1 :ontolex/canonicalForm ?node]"
                  " [?node :ontolex/writtenRep"
                  " #rdf/langstring [\"hund\" \"da\"]]}}]")
             text)
          "a new blank node is one change, and a removed one another")
      (is (= (change/locate-nodes pending nodes)
             (change/try-read text))))
    (is (= (str "[{:add #{[:dn/new-sense-1 :rdf/type :ontolex/LexicalSense]"
                " [:dn/new-sense-1 :rdfs/label"
                " #rdf/langstring [\"hund\" \"da\"]]"
                " [:dn/word-1 :ontolex/sense :dn/new-sense-1]}}\n"
                " {:add #{[:dn/word-1 :wn/partOfSpeech :wn/noun]}}]")
           (change/submission
             [{:add #{[:dn/new-sense-1 :rdf/type :ontolex/LexicalSense]
                      [:dn/word-1 :ontolex/sense :dn/new-sense-1]}}
              {:add #{[:dn/word-1 :wn/partOfSpeech :wn/noun]}}
              {:add #{[:dn/new-sense-1 :rdfs/label hund]}}]
             {}))
        "a new entry is one change, with what is added to it later")))

(deftest removed-entries
  (let [removal {:retract #{[:dn/sense-1 :rdf/type :ontolex/LexicalSense]
                            [:dn/sense-1 :rdfs/label hund]
                            [:dn/word-1 :ontolex/sense :dn/sense-1]
                            [:dn/synset-1 :ontolex/lexicalizedSense
                             :dn/sense-1]}}
        pending [{:add #{[:dn/synset-1 :skos/definition "et dyr"]}} removal]
        rows    (into {}
                      (map (juxt :resource :rows))
                      (changes/sections pending {}))
        removed (fn [entry]
                  (for [{:keys [property fields]} (get rows entry)
                        {:keys [value status]}    fields
                        :when                     (= status :retracted)]
                    [property value]))]
    (is (= [[:rdf/type :ontolex/LexicalSense] [:rdfs/label hund]]
           (removed :dn/sense-1))
        "an entry that is removed as a whole lists every value that it had")
    (is (= [[:ontolex/sense :dn/sense-1]] (removed :dn/word-1))
        "and each entry that pointed to it lists the link that it loses")
    (is (= [[:ontolex/lexicalizedSense :dn/sense-1]] (removed :dn/synset-1)))
    (is (= (str "[{:add #{[:dn/synset-1 :skos/definition \"et dyr\"]}}\n"
                " {:retract #{[:dn/sense-1 :rdf/type :ontolex/LexicalSense]"
                " [:dn/sense-1 :rdfs/label #rdf/langstring [\"hund\" \"da\"]]"
                " [:dn/synset-1 :ontolex/lexicalizedSense :dn/sense-1]"
                " [:dn/word-1 :ontolex/sense :dn/sense-1]}}]")
           (change/submission pending {}))
        "the removal is submitted as one change")
    (testing "two removals that share an entry"
      (let [word    (update removal :retract conj
                            [:dn/word-1 :rdf/type :ontolex/Word])
            synset  (update removal :retract conj
                            [:dn/synset-1 :rdf/type :ontolex/LexicalConcept])
            pending [word synset]
            shown   (for [{:keys [rows]} (changes/sections pending {})
                          {:keys [subject property fields]} rows
                          {:keys [value]} fields]
                      [subject property value])]
        (is (= (into (:retract word) (:retract synset)) (set shown)))
        (is (apply distinct? shown)
            "are listed with each of their triples once")
        (is (= 1 (count (re-seq #":retract" (change/submission pending {}))))
            "and are submitted as one change")))))

(deftest unreferenced-resources
  (let [removal {:retract     #{[:dn/synset-1 :rdf/type
                                 :ontolex/LexicalConcept]}
                 :unreference #{:dn/synset-1}}
        opts    {:languages ["da" "en"]
                 :changes   [removal]
                 :nodes     {}
                 :k->label  {:wn/hypernym "har overbegreb"}}
        html    #(rum/render-static-markup (changes/changes-list %))
        result  (fn [n]
                  {:focus-node (keyword "dn" (str "synset-9" n))
                   :severity   :sh/Warning
                   :message    #{#rdf/langstring ["bør have et overbegreb" "da"]
                                 #rdf/langstring ["should have a hypernym"
                                                  "en"]}})]
    (is (= [:dn/synset-1] (map :resource (changes/sections [removal] {})))
        "a resource that only refers to a removed one has no section")
    (is (str/includes? (change/submission [removal] {})
                       ":unreference #{:dn/synset-1}")
        "the submitted change has the rule, and not the references")
    (is (not (str/includes? (html opts) "Henvisninger hertil"))
        "the references aren't counted before the server has said")
    (is (str/includes?
          (html (assoc opts :references
                            {:ids    #{:dn/synset-1}
                             :counts {:dn/synset-1 {:wn/hypernym 39
                                                    :wn/also     2}}}))
          "Henvisninger hertil fjernes også: 39 × har overbegreb, 2 × also")
        "then the removed resource says how many go, by property")
    (is (not (str/includes?
               (html (assoc opts
                       :changes [(dissoc removal :unreference)]
                       :references {:ids    #{:dn/synset-1}
                                    :counts {:dn/synset-1 {:wn/hypernym 39}}}))
               "Henvisninger hertil"))
        "a count that was made for other changes isn't shown")
    (testing "what the check says about other resources"
      (let [few  (html (assoc opts :check {:results (map result (range 3))}))
            many (html (assoc opts :check {:results (map result (range 50))}))]
        (is (= 3 (count (re-seq #"bør have et overbegreb" few)))
            "is listed for each of a few, in the language of the reader")
        (is (= 1 (count (re-seq #"bør have et overbegreb" many)))
            "and summed up by message for many")
        (is (str/includes? many "Ressourcer: 50"))
        (is (str/includes?
              (html (assoc opts
                      :languages ["en" nil "da"]
                      :check {:results [(result 1)]}))
              "<span lang=\"en\">should have a hypernym</span>")
            "an English reader gets the English message")))))

(deftest facts-and-merged-files
  (let [opts   {:languages ["da" "en"] :release "2026-10-02"}
        html   (fn [component m]
                 (rum/render-static-markup (component (merge opts m))))
        facts  (fn [m]
                 (map second (re-seq #"<dd>(.*?)</dd>"
                                     (str/replace (html changes/facts m)
                                                  #"</?span[^>]*>" ""))))
        files  [{:name "2026-11-10T1554-links.edn" :changes 10}
                {:name "2026-11-27T1406-spaces.edn" :changes 2}]
        change {:add #{[:dn/word-1 :rdfs/comment "x"]}}
        saved  {:merged-files files
                :changes      [change]
                :saved        [change]
                :saved-as     "2026-11-27T1406-spaces.edn"}
        button #(count (re-seq #"Ryd listen" %))]
    (testing "the three facts above the controls"
      (is (= ["2026-10-02" "Ingen ændringer" "Ingen ændringer"]
             (facts {}))
          "the release, what is merged since and what is pending")
      (is (= ["2026-10-02" "12 ændringer" "1 ændring, gemt som fil"]
             (facts saved)))
      (is (= ["2026-10-02" "12 ændringer" "1 ændring, åbnet på GitHub"]
             (facts (assoc saved :on-github? true)))
          "a pull request was opened with the changes")
      (is (= ["2026-10-02" "12 ændringer" "2 ændringer, ikke gemt som fil"]
             (facts (update saved :changes conj
                            {:add #{[:dn/word-1 :rdfs/comment "y"]}})))
          "an edit after the file was saved")
      (is (= ["2026-10-02" "1 change" "No changes"]
             (facts {:languages    ["en" "da"]
                     :merged-files [{:name "a.edn" :changes 1}]})))
      (is (str/includes? (html changes/facts saved) "role=\"status\"")
          "the pending number is a status"))
    (testing "the file that the changes were saved as is merged"
      (let [note (html changes/merged-notes saved)]
        (is (str/includes? note "Filen 2026-11-27T1406-spaces.edn er flettet"))
        (is (= 1 (button note))
            "a button on the line of the warning removes the changes"))
      (is (zero? (button (html changes/merged-file-list saved)))
          "and the list of the files has no second button"))
    (testing "a file that may be merged under another name"
      (let [renamed (assoc saved :saved-as "2026-11-20T0900-other.edn")
            listed  (html changes/merged-file-list renamed)]
        (is (not (str/includes? (html changes/merged-notes renamed) "flettet"))
            "nothing warns about it")
        (is (str/includes? listed "<li>2026-11-27T1406-spaces.edn (2)</li>")
            "the files are listed at the end of the page")
        (is (str/includes? listed "under et andet navn"))
        (is (= 1 (button listed))
            "with the button that removes the changes")
        (is (zero? (button (html changes/merged-file-list
                                 (assoc renamed :changes []))))
            "but not when there are no changes to remove")
        (is (= "" (html changes/merged-file-list {}))
            "a site without merged files has no list")))
    (let [problem (html changes/merged-notes
                        {:merged-problem "It is for another release"})]
      (is (str/includes? problem "kunne ikke indlæses")
          "the site couldn't load its merged file")
      (is (str/includes? problem
                         "<span lang=\"en\">It is for another release</span>")
          "which opens to show why, as the server said it"))))

(deftest odd-changes
  (let [opts {:languages ["da" "en"] :nodes {}}
        html #(rum/render-static-markup (changes/page (assoc opts :changes %)))]
    ;; whatever the browser's storage takes has to be shown
    (doseq [[what text] (merge bad/malformed bad/odd)
            :let  [changes (:changes (change/read-file text))]
            :when (session/usable? {:changes changes})]
      (is (not (str/includes? (html changes) "kan ikke vises")) what))
    ;; the browser draws this in place of a section that fails to render
    (let [unshown (rum/render-static-markup (changes/unshown opts :dn/word-1))]
      (is (str/includes? unshown "Ændringerne i dn:word-1 kan ikke vises."))
      (is (str/includes? unshown
                         "aria-label=\"Fjern ændringerne i dn:word-1\"")
          "its button says which changes it takes away"))))
