(ns dk.cst.dannet.web.section
  "The sections of an entity page and the properties each one shows, chosen
  by the rdf:type of the entity."
  (:require #?(:clj [clojure.core.memoize :as memo])
            [dk.cst.theophrastus.term :refer [->LangString]]
            [dk.cst.dannet.shared :as shared]))

(def core-shapes
  "The core shapes that have custom section definitions."
  #{:ontolex/LexicalConcept
    :ontolex/LexicalSense
    :ontolex/LexicalEntry
    :ontolex/Word
    :ontolex/MultiwordExpression
    :ontolex/Affix
    :dns/OntologicalType
    :dns/PolysemyPattern})

(def shape-hierarchy
  "Hierarchy used to dispatch subclasses of the core OntoLex shapes,
  e.g. DanNet words are ontolex:Word while the OEWN just uses
  ontolex:LexicalEntry directly. FrameNet frame elements assert one of the
  four pmofn: status classes, dispatched as pmofn:FrameElement."
  (-> (make-hierarchy)
      (derive :ontolex/Word :ontolex/LexicalEntry)
      (derive :ontolex/MultiwordExpression :ontolex/LexicalEntry)
      (derive :ontolex/Affix :ontolex/LexicalEntry)
      (derive :pmofn/CoreFrameElement :pmofn/FrameElement)
      (derive :pmofn/PeripheralFrameElement :pmofn/FrameElement)
      (derive :pmofn/ExtraThematicFrameElement :pmofn/FrameElement)
      (derive :pmofn/CoreUnexpressedFrameElement :pmofn/FrameElement)))

(defn shape-dispatch
  "Return the core shape of `entity` based on its rdf:type (or :default).
  Handles both single keyword and collection values for rdf:type."
  [{:keys [rdf/type] :as entity}]
  (if (coll? type)
    (or (some core-shapes type)
        :default)
    type))

(defmulti defined-sections
  "The [id ks] sections of `entity`, where ks is a vector of properties or a
  predicate of [k v] entries, and the :top id is the untitled top section."
  shape-dispatch :hierarchy #'shape-hierarchy)

(def titles
  "The titles of the page sections, by section id. The :patterns section is
  shared by the systematic polysemy rows on sense/synset pages and the
  frame-to-frame relations on frame pages."
  {:lexical        #{(->LangString "Lexical context" "en")
                     (->LangString "Leksikalsk kontekst" "da")}
   :semantic       #{(->LangString "Semantic relations" "en")
                     (->LangString "Betydningsrelationer" "da")}
   :cross-link     #{(->LangString "External links" "en")
                     (->LangString "Eksterne forbindelser" "da")}
   :usage          #{(->LangString "Usage" "en")
                     (->LangString "Anvendelse" "da")}
   :patterns       #{(->LangString "Systematic patterns" "en")
                     (->LangString "Systematiske mønstre" "da")}
   :frame-elements #{(->LangString "Frame elements" "en")
                     (->LangString "Rammeelementer" "da")}
   :other          #{(->LangString "Other" "en")
                     (->LangString "Andet" "da")}})

(def frame-relations
  "The semantic FrameNet frame-to-frame relations, including our declared
  dns:inheritedByFrame inverse; PreMOn's editorial relations are never
  asserted."
  [:pmofn/inheritsFrom
   :dns/inheritedByFrame
   :pmofn/uses
   :pmofn/subframeOf
   :pmofn/perspectiveOn
   :pmofn/precedes
   :pmofn/isCausativeOf
   :pmofn/isInchoativeOf])

(def fe-relations
  "The frame element counterparts of frame-relations, including our declared
  dns:inheritedByRole inverse, plus the intra-frame excludes/requires
  constraints between roles."
  [:pmofn/inheritsFromFER
   :dns/inheritedByRole
   :pmofn/usesFER
   :pmofn/subframeOfFER
   :pmofn/perspectiveOnFER
   :pmofn/precedesFER
   :pmofn/isCausativeOfFER
   :pmofn/isInchoativeOfFER
   :pmofn/excludesFrameElement
   :pmofn/requiresFrameElement])

(def top-section
  [:top [:rdf/type
         :skos/definition
         :wn/definition
         :dns/ontologicalType
         :rdfs/comment
         :vann/preferredNamespacePrefix
         :dc/description
         :dcat/downloadURL]])

(def semantic-section
  [:semantic shared/semantic-rels?])

(def cross-link-section
  [:cross-link
   [:owl/sameAs
    :wn/ili
    :dns/iliOf                                              ; inverse of wn:ili
    :wn/eq_synonym
    :dns/eqHyponym
    :dns/eqHypernym
    :dns/eqSimilar]])

(def lexical-section
  [:lexical
   [:wn/partOfSpeech
    :wn/example
    :lexinfo/partOfSpeech
    :lexinfo/senseExample
    ;; TODO: lexinfo:dating and lexinfo:register of a sense belong next to
    ;; the frequency. They are among the other properties now, and moving
    ;; them changes the read pages of about 700 senses.
    :lexinfo/frequency
    :lexinfo/usageNote
    :dns/sentiment
    :dns/gender
    :ontolex/writtenRep
    :ontolex/canonicalForm
    :ontolex/otherForm
    :ontolex/evokes
    :ontolex/isEvokedBy
    :ontolex/sense
    :ontolex/isSenseOf
    :ontolex/lexicalizedSense
    :ontolex/isLexicalizedSenseOf]])

(def synset-lexical-section
  "Like `lexical-section`, but omitting the usage examples which are instead
  displayed as part of the synset summary."
  (let [[id ks] lexical-section]
    [id (vec (remove #{:lexinfo/senseExample :wn/example} ks))]))

(defmethod defined-sections :ontolex/LexicalConcept
  [entity]
  [[:top [:rdf/type
          :skos/definition
          :wn/definition                                    ; used by OEWN
          :wn/lexfile
          :dns/ontologicalType
          :pmofn/semType                                    ; used by frames
          :lexinfo/senseExample                             ; supplemented (DanNet)
          :wn/example                                       ; used by OEWN
          :dns/frameOf]]                                    ; used by frames
   semantic-section
   ;; dns:frame covers the frames supplemented onto synsets from the COR.SEM
   ;; senses linking them (see query/supplement-synset).
   [:patterns (into [:dns/frame
                     :dns/alternatesTo
                     :dns/alternatesFrom
                     :dns/alternatesWith]
                    frame-relations)]
   [:frame-elements [:pmo/semRole
                     :pmofn/feCoreSet]]
   synset-lexical-section
   ;; dns:source (the DDO deep links supplemented from the senses) and
   ;; dns:linkedSynsetOf are kept out of the shared cross-link-section, which
   ;; doubles as the synset relation probe in web.instance/find-synset-relations.
   (update cross-link-section 1 #(conj (into [:dns/source] %) :dns/linkedSynsetOf))])

(defmethod defined-sections :ontolex/LexicalSense
  [entity]
  [[:top [:rdf/type
          :skos/definition
          :dns/simpleOntologicalType
          :dns/frame
          :lexinfo/senseExample
          :skos/note]]
   semantic-section                                         ; OEWN sense-level rels
   [:patterns [:dns/polysemyPattern
               :dns/alternatesTo
               :dns/alternatesFrom
               :dns/alternatesWith]]
   [:lexical [:ontolex/isLexicalizedSenseOf
              :ontolex/isSenseOf
              :dns/sentiment
              :dns/centrality
              :lexinfo/frequency
              :lexinfo/usageNote]]
   [:cross-link [:dns/source                                ; DDO deep link
                 :owl/sameAs
                 :dns/linkedSynset
                 :dns/linkedSenseOf
                 :dns/eqSense
                 :dns/eqNearSense
                 :dns/hypernymAnchor]]])

(defmethod defined-sections :ontolex/LexicalEntry
  [entity]
  ;; Also covers ontolex:Word, ontolex:MultiwordExpression and ontolex:Affix
  ;; (DanNet) through `shape-hierarchy`; the OEWN types its entries as
  ;; ontolex:LexicalEntry.
  [[:top [:rdf/type
          :lexinfo/partOfSpeech
          :wn/partOfSpeech
          :dns/gender]]
   semantic-section
   [:lexical [:ontolex/canonicalForm
              :ontolex/otherForm
              :ontolex/lexicalForm
              :ontolex/writtenRep
              :lexinfo/morphosyntacticProperty
              :ontolex/sense
              :ontolex/evokes]]
   [:cross-link [:owl/sameAs
                 :dns/linkedSense
                 :dns/source]]])

(defmethod defined-sections :dns/OntologicalType
  [entity]
  ;; The rdf:_N membership rows join the top section, where the frontend
  ;; table folds them into a single rdfs:member row.
  [[:top (into [:rdf/type] (filter shared/member-property? (keys entity)))]
   [:usage [:dns/ontologicalTypeOf
            :dns/simpleOntologicalTypeOf]]])

(defmethod defined-sections :dns/PolysemyPattern
  [entity]
  ;; The rdf:_N membership rows join the top section, where the frontend
  ;; table folds them into a single rdfs:member row.
  [[:top (into [:rdf/type]
               (concat (filter shared/member-property? (keys entity))
                       [:dns/patternGroup
                        :rdfs/comment]))]
   [:usage [:dns/polysemyPatternOf]]])

(defmethod defined-sections :pmofn/FrameElement
  [entity]
  [[:top [:rdf/type
          :skos/definition
          :dns/roleOf
          :pmofn/semType
          :pmo/abbreviation]]
   [:patterns fe-relations]
   cross-link-section])

(defmethod defined-sections :pmofn/SemType
  [entity]
  [[:top [:rdf/type
          :skos/definition
          :pmofn/subTypeOf]]
   [:usage [:dns/semTypeOf]]
   cross-link-section])

(defmethod defined-sections :default
  [entity]
  [top-section
   semantic-section
   lexical-section
   cross-link-section])

(defn add-other-section
  "Expand `sections` to include 'Other' (containing the remainder an entity)."
  [sections]
  (let [ks-defs     (map second sections)
        ks          (set (apply concat (filter coll? ks-defs)))
        in-section? (apply some-fn (comp ks first) (filter fn? ks-defs))]
    (conj sections [:other (complement in-section?)])))

;; Memoization unbounded in CLJS since core.memoize is CLJ-only!
#?(:clj  (alter-var-root #'add-other-section #(memo/lu % :lu/threshold 100))
   :cljs (def add-other-section (memoize add-other-section)))

(defn page-sections
  "Get page sections as a coll of [id ks] for the `entity`."
  [entity]
  (add-other-section (defined-sections entity)))
