(ns dk.cst.dannet.editable
  "What edit mode lets an editor change and what it offers, as data.

  Edit mode knows nothing about DanNet: its locks and fields read these
  rules from the :edit-rules of the page (see dk.cst.dannet.web.ui.edit.lock and
  dk.cst.dannet.web.ui.edit, which say what each key means). To let more of
  the data be edited, change the rules.

  The rules are about the editor only. What a property is belongs in the
  RDF schemas, and what a valid entry looks like belongs in the editorial
  shapes, which edit mode reads as the constraints of a page (see
  dk.cst.dannet.db.shapes/property-constraints)."
  (:require [dk.cst.dannet.editable.input-types :as input-types]
            [dk.cst.dannet.shared :as shared]))

(defn- word-template
  "The template of a new word of the `class`, which the editor calls `name`
  in each language, made from a lemma that fits the `pattern`.

  The lemma is the written form of the canonical form of the word, and the
  label of the word is the lemma in quotes."
  [class name pattern]
  {:name name
   :new  '{?word "word"}
   :add  (conj '#{[?word :rdfs/label ?label]
                  [?word :ontolex/canonicalForm _form]
                  [_form :ontolex/writtenRep ?lemma]}
               ['?word :rdf/type class])
   :ask  {'?lemma {:lang "da" :pattern pattern}}
   :from '{?label [?lemma "\"%s\""]}})

(def rules
  "DanNet's rules for edit mode: which resources have fields, which of their
  properties never do, which languages the dropdown of a text offers, what
  a new entry is made of, and which classes have an input type of their own."
  {;; Only the dataset itself can be edited: the ontological types (dnt:),
   ;; the concepts (dnc:) and the schema (dns:) define what the entries
   ;; mean, so a change to one of them changes every entry that uses it.
   :namespaces      #{"dn"}

   ;; The release build writes skos:inScheme for every resource, so an edit
   ;; to it would be overwritten at the next release. What the build writes
   ;; here and under :derived-by-class is in dk.cst.dannet.db.derived, and
   ;; a test there checks that the two agree.
   ;;
   ;; dns:inherited is a legacy property, which marks the values that were
   ;; inherited in the original dataset. No build writes it, but it is
   ;; locked in the same way.
   ;; TODO: maybe have the build write it again, to mark what new data
   ;; inherits.
   :derived         #{:dns/inherited :skos/inScheme}

   ;; The labels of a synset are made from its senses, while the label of
   ;; a word is written by hand. The synsets of a word follow from its
   ;; senses.
   :derived-by-class
   {:ontolex/LexicalConcept      #{:rdfs/label :dns/shortLabel}
    :ontolex/Word                #{:ontolex/evokes}
    :ontolex/MultiwordExpression #{:ontolex/evokes}
    :ontolex/Affix               #{:ontolex/evokes}}

   ;; A synset stays a synset: its page, its shapes and its place in the
   ;; dataset all follow from its type. Only the removal of a whole entry
   ;; retracts a type, which is how such a change is told from any other
   ;; (see dk.cst.dannet.change/removed).
   :fixed           #{:rdf/type}

   ;; Danish, English or no language, for a text whose shape names none.
   :languages       ["da" "en" nil]

   ;; A hint and not a rule of the data: a synset may have no subject at
   ;; all, which SHACL Core can't tell apart from a missing translation.
   :translated      #{:dc/description :dc/subject :rdfs/comment}

   ;; A template (see dk.cst.dannet.entry) only says how the entries are
   ;; linked and what a value starts as. What an entry must have besides is
   ;; in the editorial shapes.
   ;;
   ;; The label of a sense starts as the lemma, which is the label of its
   ;; word without the quotes. A word that evokes a synset has a sense in it
   ;; already, since the build writes that link from the senses.
   ;;
   ;; TODO: number the label of a new sense as DDO does, e.g. hund_1§1, once
   ;; it is settled how DanNet numbers a sense that it makes itself.
   :entries
   (merge
     '{:ontolex/LexicalSense
       {:new  {?sense "sense"}
        :add  #{[?sense :rdf/type :ontolex/LexicalSense]
                [?sense :rdfs/label ?label]
                [?word :ontolex/sense ?sense]
                [?synset :ontolex/lexicalizedSense ?sense]}
        :ask  {?word   [:ontolex/Word
                        :ontolex/MultiwordExpression
                        :ontolex/Affix]
               ?synset [:ontolex/LexicalConcept]}
        :from {?label [?word :rdfs/label #"^\"(.*)\"$"]}
        :note {:da "En ny betydning knytter ordet til synsettet."
               :en "A new sense links the word to the synset."}
        :once {:link   [?word :ontolex/evokes ?synset]
               :reason {:da "Ordet er allerede i synsettet"
                        :en "The word is already in the synset"}}}

       ;; A synset has nothing of its own from the start: the build writes
       ;; its label from its senses (see :derived-labels).
       :ontolex/LexicalConcept
       {:name {:da "Nyt synset" :en "New synset"}
        :new  {?synset "synset"}
        :add  #{[?synset :rdf/type :ontolex/LexicalConcept]}}}

     ;; A word has one of three classes, which follows from its lemma, as it
     ;; does for every word in the data: a lemma with a space is a multiword
     ;; expression, and one with a hyphen at either end is an affix.
     {:ontolex/Word
      (word-template :ontolex/Word
                     {:da "Nyt ord" :en "New word"}
                     #"^[^\s-](\S*[^\s-])?$")

      :ontolex/MultiwordExpression
      (word-template :ontolex/MultiwordExpression
                     {:da "Nyt flerordsudtryk" :en "New multiword expression"}
                     #"^\S+( \S+)+$")

      :ontolex/Affix
      (word-template :ontolex/Affix
                     {:da "Nyt affiks" :en "New affix"}
                     #"^(-\S+|\S+-)$")})

   ;; The labels that the build writes, which a new entry is shown with
   ;; until then: for each class, the property that leads to the entries
   ;; whose labels it is made of, and the function that makes it of them.
   :derived-labels  {:ontolex/LexicalConcept [:ontolex/lexicalizedSense
                                              shared/synset-label]}

   ;; A value of one of these classes has an input type of its own (see
   ;; dk.cst.dannet.web.ui.edit.input-type), whose search also finds an entry of
   ;; the class for the gap of a template.
   :input-types     {:dns/OntologicalType    input-types/ontological-type
                     :ontolex/LexicalConcept input-types/synset
                     :ontolex/Word           input-types/word}})
