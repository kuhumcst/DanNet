(ns dk.cst.dannet.change-test
  (:require [clojure.test :refer [deftest is testing]]
            [dk.cst.dannet.bad-files :as bad]
            [dk.cst.dannet.change :as change])
  (:import [clojure.lang ExceptionInfo]))

(def ^:private hund #rdf/langstring ["hund" "da"])
(def ^:private hunde #rdf/langstring ["hunde" "da"])

(def ^:private old-hypernym [:dn/synset-1 :wn/hypernym :dn/synset-2])
(def ^:private new-hypernym [:dn/synset-1 :wn/hypernym :dn/synset-3])

(deftest pending-changes
  (testing "each edit is a change of its own"
    (is (= [{:retract #{old-hypernym}} {:add #{new-hypernym}}]
           (-> [] (change/retract old-hypernym) (change/add new-hypernym)))))
  (testing "adding a retracted triple back drops the retraction"
    (is (= [] (-> [] (change/retract old-hypernym) (change/add old-hypernym)))))
  (testing "retracting an added triple drops the addition"
    (is (= [{:retract #{old-hypernym}}]
           (-> []
               (change/retract old-hypernym)
               (change/add new-hypernym)
               (change/retract new-hypernym)))))
  (testing "an edit made twice is made once"
    (is (= [{:add #{new-hypernym}}]
           (-> [] (change/add new-hypernym) (change/add new-hypernym))))
    (is (= [{:retract #{old-hypernym}}]
           (-> [] (change/retract old-hypernym) (change/retract old-hypernym))))
    (is (= [{:retract #{old-hypernym} :add #{new-hypernym}}]
           (-> []
               (change/replace old-hypernym new-hypernym)
               (change/replace old-hypernym new-hypernym)))))
  (testing "an edit is undone by a triple that it is part of"
    (is (= [{:retract #{old-hypernym}}]
           (-> []
               (change/retract old-hypernym)
               (change/replace [:dn/synset-1 :rdfs/label "a"]
                               [:dn/synset-1 :rdfs/label "b"])
               (change/without-triple [:dn/synset-1 :rdfs/label "b"]))))))

(deftest changes-to-a-property
  (let [label   (fn [v] [:dn/synset-1 :rdfs/label v])
        changes (-> []
                    (change/replace (label "a") (label "a2"))
                    (change/retract (label "b"))
                    (change/add (label "d"))
                    (change/retract [:dn/synset-2 :rdfs/label "x"])
                    (change/retract [:dn/synset-1 :rdfs/comment "y"]))]
    (is (= {:added     #{"a2" "d"}
            :retracted #{"a" "b"}
            :replaced  {"a" ["a2"]}}
           (change/property-changes changes :dn/synset-1 :rdfs/label))
        "only the changes to the property of the subject")
    (is (= {:added #{} :retracted #{} :replaced {}}
           (change/property-changes changes :dn/synset-3 :rdfs/label)))
    (is (= #{:rdfs/label :rdfs/comment}
           (change/changed-properties changes :dn/synset-1))
        "the properties of the subject that have a change")
    (is (= #{} (change/changed-properties changes :dn/synset-3)))
    (is (= #{:wn/hypernym}
           (change/changed-properties
             [{:where   [[:dn/synset-1 :ontolex/canonicalForm '?f]]
               :retract #{['?f :ontolex/writtenRep "a"] old-hypernym}
               :add     #{['?f :ontolex/writtenRep "b"] new-hypernym}}]
             :dn/synset-1))
        "not those of a subject that a pattern leads to")))

(deftest replacements
  (let [newer-hypernym [:dn/synset-1 :wn/hypernym :dn/synset-4]
        replaced       (change/replace [] old-hypernym new-hypernym)]
    (is (= [{:retract #{old-hypernym} :add #{new-hypernym}}] replaced)
        "one change retracts the old triple and adds the new one")
    (is (= [{:retract #{old-hypernym} :add #{newer-hypernym}}]
           (change/replace replaced new-hypernym newer-hypernym))
        "replacing the new triple rewrites that change")
    (is (= [] (change/replace replaced new-hypernym old-hypernym))
        "replacing it with the old triple drops the change")
    (is (= [{:add #{newer-hypernym}}]
           (change/replace [{:add #{new-hypernym}}] new-hypernym newer-hypernym))
        "an added triple is still only added")))

(deftest moves-and-taking-away
  (let [old   [:dn/synset-1 :wn/hypernym :dn/synset-2]
        new   [:dn/synset-1 :dns/orthogonalHypernym :dn/synset-2]
        other [:dn/synset-1 :wn/hypernym :dn/synset-3]
        moved (change/replace [] old new)]
    (is (= [{:value :dn/synset-2
             :from  :wn/hypernym
             :to    :dns/orthogonalHypernym}]
           (change/moves moved :dn/synset-1))
        "a change that retracts a value under one property and adds it under
        another moves the value")
    (is (empty? (change/moves (change/replace [] old other) :dn/synset-1))
        "a replaced value isn't moved")
    (is (empty? (change/moves moved :dn/synset-9))
        "and a move is of the subject that it is asked for")
    (is (= [{:retract #{old}}] (change/without-addition moved new))
        "taking a moved value away leaves it removed from its old row")
    (is (= [] (change/without-addition (change/add [] new) new))
        "taking an added value away drops its change")
    (is (= [{:retract #{old}}]
           (change/without-addition (change/replace [] old other) other))
        "taking an edited value away removes the value that it replaces")
    (is (= moved (change/without-addition moved other))
        "a triple that no change adds changes nothing")))

(deftest resources-of-changes
  (is (= #{:dn/synset-1 :wn/hypernym :dn/synset-2 :dn/synset-3
           :dn/word-1 :rdfs/label}
         (change/resources [{:retract #{old-hypernym} :add #{new-hypernym}}
                            {:add #{[:dn/word-1 :rdfs/label hund]}}]))
      "every subject, property and object that is a resource, not the texts"))

(deftest net-changes
  (is (= {:add #{new-hypernym} :retract #{old-hypernym}}
         (change/net [{:retract #{old-hypernym}} {:add #{new-hypernym}}])))
  (testing "a triple added and then retracted cancels out"
    (is (= {:add #{} :retract #{}}
           (change/net [{:add #{new-hypernym}} {:retract #{new-hypernym}}]))))
  (testing "within a change, the retractions come first"
    (is (= {:add #{} :retract #{}}
           (change/net [{:retract #{old-hypernym} :add #{old-hypernym}}])))))

(deftest checking-changes
  (let [problems #(set (map :problem (change/problems %)))]
    (is (= [] (change/problems
                {:where   [[:dn/word-1 :ontolex/canonicalForm '?f]]
                 :retract #{['?f :ontolex/writtenRep hund]}
                 :add     #{['?f :ontolex/writtenRep hunde]}})))
    (is (= [] (change/problems {:add #{new-hypernym}})) "a plain change")
    (is (= #{:unknown-key} (problems {:delete #{old-hypernym}
                                      :add    #{new-hypernym}})))
    (is (= #{:nothing-to-change}
           (problems {:where [[:dn/synset-1 :wn/hypernym '?h]]})))
    (is (= #{:not-a-triple} (problems {:add #{[:dn/synset-1 :wn/hypernym]}})))
    (is (= #{:not-a-subject} (problems {:add #{["x" :wn/hypernym :dn/s]}})))
    (is (= #{:not-a-predicate}
           (problems {:retract #{[:dn/synset-1 '?p :dn/synset-2]}})))
    (is (= #{:blank-node} (problems {:retract #{['_b1 :ontolex/writtenRep hund]}})))
    (is (= #{:unrooted-variable}
           (problems {:retract #{['?f :ontolex/writtenRep hund]}})))
    (is (= [{:problem :unbound-variable :variable '?g}]
           (change/problems
             {:where [[:dn/word-1 :ontolex/canonicalForm '?f]]
              :add   #{['?g :ontolex/writtenRep hunde]}}))
        "a typo")
    (testing "a blank node label in :add makes a new node"
      (is (= [] (change/problems
                  {:add #{[:dn/word-1 :ontolex/otherForm '_form]
                          ['_form :ontolex/writtenRep hunde]}})))
      (is (= #{'_form}
             (change/new-nodes
               {:add #{[:dn/word-1 :ontolex/otherForm '_form]
                       ['_form :ontolex/writtenRep hunde]}})))
      (is (= [{:problem :unlinked-node :node '_form}]
             (change/problems {:add #{['_form :ontolex/writtenRep hunde]}}))
          "which has to hang off a resource")
      (is (= [] (change/problems
                  {:where [[:dn/word-1 :ontolex/canonicalForm '?f]]
                   :add   #{['?f :rdfs/seeAlso '_note]
                            ['_note :rdf/value "x"]}}))
          "or off a node that a pattern finds")
      (is (= #{:blank-node :unlinked-node}
             (problems {:where [[:dn/word-1 :ontolex/otherForm '_form]]
                        :add   #{['_form :ontolex/writtenRep hunde]}}))
          "and that no pattern can name"))))

(deftest temporary-ids
  (let [synset  [:dn/new-synset-1 :rdf/type :ontolex/LexicalConcept]
        link    [:dn/new-synset-1 :ontolex/lexicalizedSense :dn/new-sense-1]
        changes [{:add #{synset link}}
                 {:where   [[:dn/new-synset-1 :wn/hypernym '?h]]
                  :retract #{['?h :wn/hyponym "<https://wordnet.dk/dannet/data/new-synset-2>"]}}]]
    (is (every? change/temporary? [:dn/new-synset-1
                                   "<https://wordnet.dk/dannet/data/new-word-12>"]))
    (is (not-any? change/temporary? [:dn/synset-1 :dn/newt-1 :dns/new-1 '_new1
                                     "new-1" "<https://example.com/new-1>"]))
    (is (= #{:dn/new-synset-1 :dn/new-sense-1
             "<https://wordnet.dk/dannet/data/new-synset-2>"}
           (change/temporary-ids changes))
        "in the patterns too")
    (is (= #{} (change/temporary-ids [{:add #{old-hypernym}}])))
    (testing "a new entry gets the first ID of its kind that isn't taken"
      (is (= :dn/new-synset-1 (change/temporary-id [] "synset")))
      (is (= :dn/new-sense-2 (change/temporary-id changes "sense")))
      (is (= :dn/new-synset-2 (change/temporary-id (take 1 changes) "synset")))
      (is (= :dn/new-word-1 (change/temporary-id changes "word"))))
    (is (empty? (change/problems (first changes)))
        "a temporary ID is an IRI like any other")
    (is (= [{:problem :not-a-temporary-id
             :id      "<https://wordnet.dk/dannet/data/new-synset-2>"}]
           (change/problems (second changes)))
        "but only in the form that is given a permanent ID")))

(deftest accepting
  (let [text (str "[;; a new synset\n"
                  " {:add #{[:dn/new-synset-10 :wn/hypernym :dn/new-synset-2]\n"
                  "         [:dn/new-synset-2 :wn/hypernym :dn/synset-1]}}\n"
                  " {:add #{[:dn/word-1 :ontolex/sense :dn/new-sense-1]}}\n"
                  " {:add #{[:dn/new-synset-1 :rdfs/label"
                  " \":dn/new-synsets\"]}}]")]
    (is (= (str "[;; a new synset\n"
                " {:add #{[:dn/synset-e15 :wn/hypernym :dn/synset-e14]\n"
                "         [:dn/synset-e14 :wn/hypernym :dn/synset-1]}}\n"
                " {:add #{[:dn/word-1 :ontolex/sense :dn/sense-e1]}}\n"
                " {:add #{[:dn/synset-e13 :rdfs/label \":dn/new-synsets\"]}}]")
           (change/accept text {"synset" 12 "word" 4}))
        "each kind counts on in the order of the temporary IDs")
    (is (= "[{:add #{[:dn/synset-1 :wn/hypernym :dn/synset-2]}}]"
           (change/accept "[{:add #{[:dn/synset-1 :wn/hypernym :dn/synset-2]}}]"
                          {}))
        "a file without new entries stays as it is")
    (is (= {"synset" 12 "sense" 2}
           (change/taken (str "[:dn/synset-e12 :dn/synset-e3 :dn/sense-e2 "
                              ":dn/sense-21000338-i1 :dn/synset-s21000338 "
                              ":dn/word-11000756-12 :dn/new-word-1]")))
        "only the numbers that were given to accepted entries count")))

(deftest made-entries
  (is (= #{:dn/synset-e1}
         (change/made
           {:retract #{[:dn/word-1 :rdf/type :ontolex/Word]}
            :add     #{[:dn/synset-e1 :rdf/type :ontolex/LexicalConcept]
                       [:dn/synset-e1 :wn/hypernym :dn/synset-2]
                       [:dn/word-1 :rdf/type :ontolex/Affix]
                       ['_form :rdf/type :ontolex/Form]}}))
      "not an entry that changes its type, and not a blank node"))

(deftest renaming
  (is (= {:where       [[:dn/new-word-2 :ontolex/canonicalForm '?f]]
          :retract     #{['?f :ontolex/writtenRep hund]}
          :add         #{[:dn/new-word-2 :ontolex/otherForm '_new3]}
          :unreference #{:dn/new-word-2}}
         (change/rename {:where       [[:dn/new-word-1 :ontolex/canonicalForm
                                        '?f]]
                         :retract     #{['?f :ontolex/writtenRep hund]}
                         :add         #{[:dn/new-word-1 :ontolex/otherForm
                                         '_new1]}
                         :unreference #{:dn/new-word-1}}
                        {:dn/new-word-1 :dn/new-word-2
                         '_new1         '_new3}))
      "in the triples under each key, and in what the change unreferences"))

(deftest files-after-pending-work
  (let [place (fn [s]
                {:subject s :property :ontolex/otherForm :new? true})
        work  {:changes [{:add #{[:dn/new-word-1 :rdf/type :ontolex/Word]
                                 [:dn/new-word-1 :ontolex/otherForm '_new1]}}]
               :nodes   {'_new1 (place :dn/new-word-1)}}
        file  {:changes [{:add #{[:dn/new-word-1 :rdf/type :ontolex/Word]
                                 [:dn/new-word-1 :ontolex/otherForm '_new1]
                                 [:dn/new-word-3 :rdf/type :ontolex/Word]}}
                         {:add #{[:dn/word-1 :ontolex/sense :dn/new-word-1]}}]
               :nodes   {'_new1 (place :dn/new-word-1)}}]
    (is (= file (change/with-file {:changes [] :nodes {}} file))
        "a file stays as it is when there is no work")
    (is (= {:changes [(first (:changes work))
                      {:add #{[:dn/new-word-2 :rdf/type :ontolex/Word]
                              [:dn/new-word-2 :ontolex/otherForm '_new2]
                              [:dn/new-word-3 :rdf/type :ontolex/Word]}}
                      {:add #{[:dn/word-1 :ontolex/sense :dn/new-word-2]}}]
            :nodes   {'_new1 (place :dn/new-word-1)
                      '_new2 (place :dn/new-word-2)}}
           (change/with-file work file))
        "a new thing of the file gets another name when the work has its
        name, also where another change or a place names it")
    (let [plain {:changes [{:add #{[:dn/word-1 :rdfs/comment "x"]}}]
                 :nodes   {}}]
      (is (= plain (change/with-file plain plain))
          "a change that the work has is made once"))
    (is (= '{_new2 _new1, _new10 _new2}
           (change/relabelled {} '[_new10 _new2]))
        "new nodes keep their order")))

(deftest new-nodes
  (let [link   [:dn/word-1 :ontolex/otherForm '_new1]
        change {:add #{link ['_new1 :ontolex/writtenRep hunde]}}]
    (is (= {'_new1 {:subject  :dn/word-1
                    :property :ontolex/otherForm
                    :new?     true}}
           (change/new-places change))
        "a new blank node has its place where the change links it")
    (is (empty? (change/new-places {:add #{new-hypernym}})))
    (is (= '[_new1 _new2] (take 2 (change/new-labels {})))
        "the label of a new node is one that the session doesn't have")
    (is (= '_new2 (first (change/new-labels (change/new-places change))))
        "so the next one counts on from the new nodes that it has")))

(deftest nodes-in-pending-changes
  (let [link    [:dn/word-1 :ontolex/otherForm '_form]
        place   {:subject  :dn/word-1
                 :property :ontolex/otherForm
                 :values   {:ontolex/writtenRep #{hund}}}
        edited  (change/replace [{:add #{new-hypernym}}]
                                ['_form :ontolex/writtenRep hund]
                                ['_form :ontolex/writtenRep hunde])
        removed (change/retract-node edited '_form place)]
    (is (= [{:add #{new-hypernym}}
            {:retract #{link ['_form :ontolex/writtenRep hund]}}]
           removed)
        "one change retracts a node and its values, in place of its edits")
    (is (= [{:add #{new-hypernym}}] (change/without-node removed '_form))
        "and dropping the changes that name the node puts it back")
    (is (= [] (change/without-node
                [{:add #{[:dn/word-1 :ontolex/otherForm '_new1]}}
                 {:add #{['_new1 :ontolex/writtenRep hunde]}}]
                '_new1))
        "or takes a new node away")
    (is (= [{:add #{[:dn/new-word-1 :rdf/type :ontolex/Word]}}]
           (change/without-node
             [{:add #{[:dn/new-word-1 :rdf/type :ontolex/Word]
                      [:dn/new-word-1 :ontolex/canonicalForm '_new1]
                      ['_new1 :ontolex/writtenRep hunde]}}]
             '_new1))
        "and a change keeps the triples that don't name the node")
    (testing "the edits to an entry"
      (let [link [:dn/synset-2 :wn/hypernym :dn/synset-1]]
        (is (= []
               (change/without-entry
                 [{:add #{[:dn/synset-1 :wn/lexfile "noun.animal"]}}
                  {:retract #{[:dn/synset-1 :wn/lexfile "noun.Tops"]}}
                  {:add #{link}}]
                 :dn/synset-1))
            "are its own triples and the additions that point to it")
        (is (= [{:retract #{link}}]
               (change/without-entry [{:retract #{link}}] :dn/synset-1))
            "and not a retraction that points to it")))))

(deftest locating-nodes
  (let [form    ['?node :ontolex/writtenRep hund]
        place   [:dn/word-1 :ontolex/canonicalForm '?node]
        nodes   {'_form {:subject  :dn/word-1
                         :property :ontolex/canonicalForm
                         :values   {:ontolex/writtenRep #{hund}}}}
        edit    {:retract #{['_form :ontolex/writtenRep hund]}
                 :add     #{['_form :ontolex/writtenRep hunde]}}
        label   {:add #{['_form :rdfs/label "x"]}}
        located (change/locate-nodes [edit label] nodes)]
    (is (= {:where   [place]
            :retract #{form}
            :add     #{['?node :ontolex/writtenRep hunde]}}
           (first located))
        "a node is found by its place, and by the value that is retracted")
    (is (= {:where [place ['?node :ontolex/writtenRep hunde]]
            :add   #{['?node :rdfs/label "x"]}}
           (second located))
        "and by its values as the changes before it leave them")
    (is (= [{:where [place form] :add #{['?node :rdfs/label "x"]}}]
           (change/locate-nodes [label] nodes)))
    (is (every? empty? (map change/problems located)))
    (is (= [{:retract #{old-hypernym}}]
           (change/locate-nodes [{:retract #{old-hypernym}}] nodes))
        "a change to a named resource stays as it is")
    (is (= [{:where   [place]
             :retract #{place form}}]
           (change/locate-nodes
             (change/retract-node [] '_form (get nodes '_form))
             nodes))
        "a removed node is found by its place and its values")
    (testing "the additions of a new node are one change"
      (let [nodes   (assoc nodes '_new1 {:subject  :dn/word-1
                                         :property :ontolex/otherForm
                                         :new?     true})
            link    [:dn/word-1 :ontolex/otherForm '_new1]
            written ['_new1 :ontolex/writtenRep hunde]
            located (change/locate-nodes [{:add #{link}}
                                          {:retract #{old-hypernym}}
                                          {:add #{written}}]
                                         nodes)]
        (is (= [{:add #{link written}} {:retract #{old-hypernym}}] located)
            "in the place of the first of them")
        (is (every? empty? (map change/problems located)))))
    (testing "the changes that name a new entry are one change"
      (let [word    [:dn/new-word-1 :rdf/type :ontolex/Word]
            form    [:dn/new-word-1 :ontolex/canonicalForm '_new1]
            written ['_new1 :ontolex/writtenRep hund]
            sense   [:dn/new-sense-1 :rdf/type :ontolex/LexicalSense]
            label   [:dn/new-sense-1 :rdfs/label hund]
            link    [:dn/new-word-1 :ontolex/sense :dn/new-sense-1]
            example [:dn/new-sense-1 :lexinfo/senseExample "en hund"]
            nodes   {'_new1 {:subject  :dn/new-word-1
                             :property :ontolex/canonicalForm
                             :new?     true}}
            located (change/locate-nodes
                      [{:add #{word form written}}
                       {:retract #{old-hypernym}}
                       {:add #{sense label}}
                       {:add #{example}}
                       {:add #{link}}
                       {:retract #{written} :add #{['_new1 :rdfs/label "x"]}}
                       {:retract #{label}}]
                      nodes)]
        (is (= [{:add #{word form sense link example ['_new1 :rdfs/label "x"]}}
                {:retract #{old-hypernym}}]
               located)
            "with the entries that they link it to, and with its new nodes,
            but without what a later change takes away again")
        (is (every? empty? (map change/problems located)))
        (is (= [{:add #{word}} {:add #{sense}}]
               (change/locate-nodes [{:add #{word}} {:add #{sense}}] nodes))
            "two new entries that no change links stay apart")))
    (testing "the removals that share an entry are one change"
      (let [sense   #{[:dn/sense-1 :rdf/type :ontolex/LexicalSense]
                      [:dn/word-1 :ontolex/sense :dn/sense-1]
                      [:dn/synset-1 :ontolex/lexicalizedSense :dn/sense-1]}
            word    {:retract (conj sense [:dn/word-1 :rdf/type :ontolex/Word])}
            synset  {:retract (conj sense [:dn/synset-1 :rdf/type
                                           :ontolex/LexicalConcept])}
            other   {:retract #{[:dn/sense-2 :rdf/type :ontolex/LexicalSense]
                                [:dn/word-2 :ontolex/sense :dn/sense-2]
                                [:dn/synset-1 :ontolex/lexicalizedSense
                                 :dn/sense-2]}}
            apart   {:retract #{[:dn/sense-3 :rdf/type :ontolex/LexicalSense]
                                [:dn/word-3 :ontolex/sense :dn/sense-3]}}
            located (change/locate-nodes [word apart synset] {})]
        (is (= #{:dn/word-1 :dn/sense-1} (change/removed word)))
        (is (empty? (change/removed {:retract #{old-hypernym}
                                     :add     #{[:dn/word-1 :rdf/type
                                                 :ontolex/Word]}})))
        (is (= [{:retract (into (:retract word) (:retract synset))} apart]
               located)
            "and no triple is retracted twice")
        (is (= [word other] (change/locate-nodes [word other] {}))
            "a removal that only shares an entry that stays is left apart")))
    (testing "what a change unreferences stays with it"
      (let [word  {:retract     #{[:dn/word-1 :rdf/type :ontolex/Word]
                                  [:dn/word-1 :ontolex/canonicalForm '_form]
                                  ['_form :ontolex/writtenRep hund]}
                   :unreference #{:dn/word-1}}
            sense {:retract     #{[:dn/sense-1 :rdf/type :ontolex/LexicalSense]
                                  [:dn/word-1 :ontolex/sense :dn/sense-1]}
                   :unreference #{:dn/sense-1}}
            [located :as all] (change/locate-nodes [word sense] nodes)]
        (is (= 1 (count all)) "two removals that share a resource are one")
        (is (= #{:dn/word-1 :dn/sense-1} (:unreference located)))
        (is (= [place] (:where located)))
        (is (empty? (change/problems located)))))))

(deftest unreferencing
  (let [removal {:retract     #{[:dn/synset-2 :rdf/type
                                 :ontolex/LexicalConcept]}
                 :unreference #{:dn/synset-2}}
        edit    {:add #{new-hypernym}}]
    (is (empty? (change/problems removal)))
    (is (empty? (change/problems {:unreference #{:dn/synset-2}}))
        "a change can unreference a resource and do nothing else")
    (is (= [{:problem :not-a-resource :resource "synset"}]
           (change/problems {:unreference #{"synset"}})))
    (is (= #{:dn/synset-2} (change/unreferenced [edit removal])))
    (is (= #{:dn/synset-2} (:unreference (change/net [edit removal]))))
    (is (not (contains? (change/net [edit]) :unreference))
        "the net of changes that unreference nothing is as before")
    (is (contains? (change/resources [{:unreference #{:dn/synset-9}}])
                   :dn/synset-9))
    (is (= [edit] (change/without-triple [edit removal] old-hypernym))
        "undoing a triple that points to an unreferenced resource undoes the
        change that unreferences it")))

(deftest bad-files
  (let [problems #(mapcat change/problems (:changes (change/read-file %)))]
    (doseq [[what text] bad/not-change-files]
      (is (nil? (change/read-file text)) what))
    (is (nil? (change/read-file nil))
        "nothing to read, e.g. a request without a body")
    (is (nil? (change/read-file :not-utf-8))
        "what stands for a text that couldn't be read")
    (doseq [[what text] bad/malformed]
      (is (seq (problems text)) what))
    (doseq [[what text] (merge bad/odd (bad/texts "real-data"))]
      (is (empty? (problems text)) what))
    (is (= [{:problem :not-a-change}] (change/problems 5)))
    (is (= {:base [] :changes [{:add #{[:dn/word-1 :rdfs/label "x"]}}]}
           (change/read-file
             "{:base [] :changes [{:add #{[:dn/word-1 :rdfs/label \"x\"]}}]}"))
        "a file can be a map of its changes and the base that they follow")
    (is (thrown-with-msg?
          ExceptionInfo #"^The file is a merged file, not a change file$"
          (change/read-file "{:release \"2026-10-02\" :files [] :changes []}"))
        "a merged file is named as what it is")
    (testing "a file from a newer version of DanNet is never read in part"
      (is (thrown-with-msg?
            ExceptionInfo #"The file has a key .* doesn't know: :format"
            (change/read-file (bad/newer "a-file-with-a-key-that-is-new.edn")))
          "a key of the file that this version doesn't know")
      (is (= [{:problem :unknown-key :key :rename}]
             (problems (bad/newer "a-change-with-a-key-that-is-new.edn")))
          "and such a key of a change is a problem of the change"))))

(deftest known-keys
  (is (nil? (change/assert-known "The file" {:changes []} [:changes :base])))
  (is (thrown-with-msg?
        ExceptionInfo #"^A change has a key .* doesn't know: :rename, \"x\"$"
        (change/assert-known "A change"
                             {:add #{} :rename {} "x" 1}
                             change/change-keys))
      "the message says what has the keys and names each of them"))
