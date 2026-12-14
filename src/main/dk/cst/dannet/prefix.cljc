(ns dk.cst.dannet.prefix
  "The prefixes of the various schemas used by DanNet, and conversions between
  their keywords, qnames, URIs and paths.

  An RDF resource is a URI in angle brackets, e.g.
  \"<https://ordregister.dk>\"."
  (:require #?(:clj [clojure.java.io :as io])
            [clojure.string :as str]
            [dk.cst.theophrastus.term :as term]))

;; NOTE: you must also edit the DanNet schema files when changing this!
(def dannet-root
  "https://wordnet.dk/dannet/")

(def schema-root
  "https://wordnet.dk/schema/")

(def export-root
  "https://wordnet.dk/export/")

(def schemas
  "The namespaces DanNet knows, by prefix, with their :uri. A schema has :alt,
  its bundled copy (or :no-schema); a dataset has the prefixes of its :export
  and its :download files. Either may name its RDF :resource."
  {'rdf     {:uri "http://www.w3.org/1999/02/22-rdf-syntax-ns#"
             :alt "schemas/external/rdf.ttl"}
   'rdfs    {:uri "http://www.w3.org/2000/01/rdf-schema#"
             :alt "schemas/external/rdfs.ttl"}
   'owl     {:uri "http://www.w3.org/2002/07/owl#"
             :alt "schemas/external/owl.ttl"}
   'wn      {:uri "https://globalwordnet.github.io/schemas/wn#" ; https official
             :alt "schemas/external/wn-lemon-1.4.ttl"}
   'svs     {:uri "http://www.w3.org/2003/06/sw-vocab-status/ns#"
             :alt "schemas/external/svs.xml"}
   'ontolex {:uri "http://www.w3.org/ns/lemon/ontolex#"
             :alt "schemas/external/ontolex.xml"}
   'lemon   {:uri "http://lemon-model.net/lemon#"
             :alt "schemas/external/lemon-model.ttl"}
   'semowl  {:uri "http://www.ontologydesignpatterns.org/cp/owl/semiotics.owl#"
             :alt "schemas/external/semiotics.owl"}
   'skos    {:uri "http://www.w3.org/2004/02/skos/core#"
             :alt "schemas/external/skos.rdf"}
   'lexinfo {:uri "http://www.lexinfo.net/ontology/3.0/lexinfo#"
             :alt "schemas/external/lexinfo-3.0.owl"}
   'marl    {:uri "http://www.gsi.upm.es/ontologies/marl/ns#"
             :alt "schemas/external/marl.n3"}
   'olia    {:uri "http://purl.org/olia/olia.owl#"
             :alt "schemas/external/olia.owl"}

   ;; Metadata-related namespaces.
   'void    {:uri "http://rdfs.org/ns/void#"
             :alt :no-schema}
   'dcat    {:uri "http://www.w3.org/ns/dcat#"
             :alt "schemas/external/dcat2.ttl"}
   'vann    {:uri "http://purl.org/vocab/vann/"
             :alt "schemas/external/vann.ttl"}
   'foaf    {:uri "http://xmlns.com/foaf/0.1/"
             :alt "schemas/external/foaf.rdf"}
   'dc      {:uri "http://purl.org/dc/terms/"
             :alt "schemas/external/dublin_core_terms.ttl"}
   'dc11    {:uri "http://purl.org/dc/elements/1.1/"
             :alt "schemas/external/dublin_core_elements.ttl"}
   'cc      {:uri "http://creativecommons.org/ns#"
             :alt "schemas/external/cc.rdf"}

   ;; Used by Open English WordNet
   'ili     {:uri "http://globalwordnet.org/ili/"
             :alt :no-schema}
   'lime    {:uri "http://www.w3.org/ns/lemon/lime#"
             :alt "schemas/external/lime.xml"}
   'schema  {:uri "http://schema.org/"
             :alt :no-schema}
   'synsem  {:uri "http://www.w3.org/ns/lemon/synsem#"
             :alt "schemas/external/synsem.xml"}
   'enl     {:uri "https://en-word.net/lemma/"
             :alt :no-schema}
   'en      {:uri "https://en-word.net/id/"
             :alt :no-schema}
   'enold   {:uri "http://wordnet-rdf.princeton.edu/id/"
             :alt :no-schema}

   ;; The COR namespace
   'cor     {:uri      "https://ordregister.dk/id/"
             :resource "<https://ordregister.dk>"
             :export   #{'dn 'cor
                         'rdf 'rdfs 'owl
                         'ontolex 'skos 'lexinfo
                         'lime 'void 'dc 'dcat}
             :download {"rdf" {:default "cor.zip"}}}

   ;; The COR.SEM sense inventory. Its resources live in the cor: namespace
   ;; (COR.SEM IDs are published by DSN like the other COR IDs), so this URI
   ;; only names the graph and the dataset resource.
   'cor-sem {:uri      "https://ordregister.dk/sem/"
             :resource "<https://ordregister.dk/sem>"
             :export   #{'dn 'dns 'dnt 'dnp 'cor 'frame
                         'rdf 'rdfs 'owl
                         'ontolex 'skos 'marl
                         'void 'dc 'dcat}
             :download {"rdf" {:default "cor-sem.zip"}}}

   ;; The PreMOn ontology modules backing the FrameNet dataset below; the
   ;; bundled copies were fetched from the (still dereferencing) ontology URIs.
   'pmo     {:uri "http://premon.fbk.eu/ontology/core#"
             :alt "schemas/external/premon-core.ttl"}
   'pmofn   {:uri "http://premon.fbk.eu/ontology/fn#"
             :alt "schemas/external/premon-fn.ttl"}

   ;; Berkeley FrameNet frames and frame elements as resources, linked from
   ;; COR.SEM senses via dns:frame and shipped as their own dataset, built
   ;; from the PreMOn rendition of FrameNet 1.7 (each resource keeps an
   ;; owl:sameAs link to its PreMOn twin, though those no longer dereference).
   ;; Our own namespace: Berkeley publishes no RDF, and a top-level URI keeps
   ;; the inventory dataset-neutral. NB: the conventional FrameNet prefix "fn"
   ;; is avoided since SPARQL preassigns it to the XPath function namespace.
   'frame   {:uri      "https://wordnet.dk/framenet/"
             :resource "<https://wordnet.dk/framenet>"
             :export   #{'frame 'pmo 'pmofn
                         'rdf 'rdfs 'owl
                         'ontolex 'skos
                         'void 'dc 'dcat}
             :download {"rdf" {:default "framenet.zip"}}}

   ;; Sentiment data
   'dds     {:uri      "https://wordnet.dk/sentiment/"
             :resource "<https://wordnet.dk/sentiment>"
             :export   #{'dn 'dns 'marl
                         'void 'dc 'dcat}
             :download {"rdf" {:default "dds.zip"}}}

   ;; The four internal DanNet namespaces.
   'dn      {:uri      (str dannet-root "data/")
             :resource (str "<" dannet-root "data>")
             :export   #{'dn 'dnc 'dns 'dnt
                         'rdf 'rdfs 'owl
                         'lime 'wn 'ontolex 'skos 'lexinfo 'marl
                         'dcat 'vann 'foaf 'dc 'void
                         'ili 'en}
             :download {"rdf"    {:default   "dannet.zip"
                                  "merged"   "dannet-dds-cor.zip"
                                  "complete" "dannet-complete.zip"}
                        "csv"    {:default "dannet-csv.zip"}
                        "wn-lmf" {:default "dannet-wn-lmf.xml.gz"}
                        "dmlex"  {:default "dannet-dmlex-da.zip"
                                  "da"     "dannet-dmlex-da.zip"
                                  "en"     "dannet-dmlex-en.zip"}}}
   'dnc     {:uri      (str dannet-root "concepts/")
             :resource (str "<" dannet-root "concepts>")
             :alt      "schemas/internal/dannet-concepts.ttl"}
   'dns     {:uri      (str dannet-root "schema/")
             :resource (str "<" dannet-root "schema>")
             :alt      "schemas/internal/dannet-schema.ttl"}
   ;; The dns:OntologicalType bags, named after their sorted dnc: members;
   ;; data rather than schema, built during bootstrap.
   'dnt     {:uri (str dannet-root "types/")
             :alt :no-schema}
   ;; The dns:PolysemyPattern seqs, named after their ordered readings;
   ;; data rather than schema, built during bootstrap.
   'dnp     {:uri (str dannet-root "patterns/")
             :alt :no-schema}

   ;; Various en->da translations included as additional data.
   'tr      {:uri (str dannet-root "translations/")
             :alt "schemas/internal/dannet-translations.ttl"}})

(def oewn-extension
  "Our extension of the OEWN containing labels for words, senses, synsets."
  {:uri      "http://wordnet.dk/oewn"                       ; only used for graph name
   :resource "http://wordnet.dk/oewn"
   :export   #{'rdfs 'en 'enl}
   :download {"rdf" {:default "oewn-extension.zip"}}})

(def zip-file->uri
  (into {} (for [{:keys [uri download]} (conj (vals schemas) oewn-extension)
                 :let [zip-file (get-in download ["rdf" :default])]
                 :when zip-file]
             [zip-file uri])))

(def internal-prefixes
  #{'dn 'dnc 'dns 'dnt 'dnp 'frame})

(def dnf-uri
  "Namespace for custom ARQ SPARQL functions (registered as the `dnf` prefix)."
  (str dannet-root "function/"))

(def prefixes
  "The prefixes of the `schemas`, plus xsd and the dnf prefix of the SPARQL
  functions, as Theophrastus takes them: each prefix as a keyword, mapped to
  its namespace IRI in angle brackets."
  (into term/default-prefixes
        (map (fn [[prefix uri]]
               [(keyword prefix) (str "<" uri ">")]))
        (assoc (update-vals schemas :uri) 'dnf dnf-uri)))

(def rdfa-prefixes
  (->> schemas
       (map (fn [[k {:keys [uri]}]]
              (str (name k) ": " uri)))
       (str/join "\n")))

(defn kw->qname
  "The qname of the namespaced keyword `kw`, e.g. \"dn:synset-1\"; nil for
  anything else."
  [kw]
  (when (and (keyword? kw) (namespace kw))
    (str/replace-first (str (symbol kw)) #"/" ":")))

(defn rdfa-val
  "Convert an RDF value `v` (or collection of values) into a space-separated
  string of qnames/CURIEs suitable for use in RDFa attributes."
  [v]
  (if (coll? v)
    (some->> (keep kw->qname v)
             (seq)
             (str/join " "))
    (kw->qname v)))

(defn kw->uri
  "The full URI of the keyword `kw` with a known prefix, e.g.
  \"https://wordnet.dk/dannet/data/synset-1\"."
  [kw]
  (term/iri kw prefixes))

(defn qname->kw
  [qname]
  (when qname
    (let [[prefix local-name] (str/split qname #":")]
      (keyword prefix local-name))))

(def site-root
  "The scheme and domain of the DanNet site, e.g. \"https://wordnet.dk\"."
  (re-find #"^https?://[^/]+" dannet-root))

(def local-page
  "The address of a page of a local copy of the site, with its path as the
  group."
  #"https?://localhost(?::\d+)?(/.*)")

(def namespaces
  "The prefix and IRI of every namespace that DanNet knows, the longest IRI
  first, so that an IRI is matched to its most specific namespace."
  (->> schemas
       (keep (fn [[prefix {:keys [uri]}]]
               (when uri
                 [prefix uri])))
       (sort-by (comp count second) >)))

(defn ->resource
  "The resource that the text `s` names, as a keyword, or nil when it names
  none: a prefixed name such as dn:synset-3047, an IRI with or without angle
  brackets, or the address of a page of the site or of a local copy of it."
  [s]
  (let [s   (-> (str/trim s)
                (str/replace #"^<|>$" "")
                (str/replace #"\?.*$" ""))
        iri (if-let [[_ path] (re-matches local-page s)]
              (str site-root path)
              s)
        [prefix uri] (first (filter (fn [[_ uri]]
                                      (and (str/starts-with? iri uri)
                                           (not= iri uri)))
                                    namespaces))]
    (if prefix
      (keyword (str prefix) (subs iri (count uri)))
      (when-let [[_ prefix local-name] (re-matches #"([A-Za-z][\w-]*):(\S+)" s)]
        (when (contains? schemas (symbol prefix))
          (keyword prefix local-name))))))

;; https://github.com/pedestal/pedestal/issues/477#issuecomment-256168954
(defn remove-trailing-separator
  "Remove trailing separator (/ or #) from `uri`."
  [uri]
  (let [last-char (last uri)]
    (if (or (= \/ last-char) (= \# last-char))
      (subs uri 0 (dec (count uri)))
      uri)))

(defn rdf-resource->uri
  "Remove < and > from `resource` to return its URI."
  [resource]
  (subs resource 1 (dec (count resource))))

(defn- partition-str
  "Partition a string `s` by the character `c`. Works similar to str/split,
  except the splitting patterns are kept in the returned partitions."
  [c s]
  (map (partial apply str) (partition-by (partial = c) s)))

(defn- guess-parts
  [uri]
  (cond
    (re-find #"#" uri)
    (partition-str \# uri)

    (re-find #"/" uri)
    (partition-str \/ uri)))

(defn guess-local-name
  "Given a `resource` with an unknown namespace, attempt to guess the local name."
  [resource]
  (last (guess-parts (rdf-resource->uri resource))))

(defn guess-ns
  "Given a `resource` with an unknown namespace, attempt to guess the namespace."
  [resource]
  (str/join (butlast (guess-parts (rdf-resource->uri resource)))))

(defn registered-export
  "Return the filename registered for `prefix`, `type` and `variant`, or nil
  if there is none."
  [type prefix variant]
  (get-in (assoc schemas 'oewn-extension oewn-extension)
          [prefix :download type (or variant :default)]))

(defn export-file
  "Return filename registered for `prefix` and `type`; accepts `variant` too."
  [type prefix & [variant]]
  (doto (registered-export type prefix variant)
    (assert)))

(defn prefix->schema-path
  "Return resource path for schema registered at `prefix`, or nil if there is
  none. Some prefixes have :no-schema or a URL in place of a path."
  [prefix]
  (get-in schemas [prefix :alt]))

(def schema-uris
  "URIs where relevant schemas can be fetched."
  (->> (for [{:keys [alt uri export]} (vals schemas)]
         (when-not export
           (if alt
             (cond
               (= alt :no-schema)
               nil

               (or (str/starts-with? alt "http://")
                   (str/starts-with? alt "https://"))
               alt

               :else
               #?(:clj  (io/resource alt)
                  :cljs nil))
             uri)))
       (filter some?)))

(defn prefix->uri
  "Return the URI registered for a `prefix`."
  [prefix]
  (-> schemas prefix :uri))

(defn uri->prefix
  "Return the prefix registered for `uri`, or nil."
  [uri]
  (loop [[[k m] & schemas'] schemas]
    (if (= uri (:uri m))
      k
      (when (not-empty schemas')
        (recur schemas')))))

(def dn-uri
  (prefix->uri 'dn))

;; NOTE: graph covers both en and enl prefixes
(def oewn-uri
  "https://en-word.net/")

(def oewn-extension-uri
  (:uri oewn-extension))

(def ili-uri
  (prefix->uri 'ili))

(def dds-uri
  (prefix->uri 'dds))

(def cor-uri
  (prefix->uri 'cor))

(def cor-sem-uri
  (prefix->uri 'cor-sem))

(def framenet-uri
  (prefix->uri 'frame))

(def not-for-export
  #{oewn-uri
    oewn-extension-uri                                      ; exports separately
    ili-uri})

(defn- invert-map
  [m]
  (into {} (for [[group prefixes] m
                 prefix prefixes]
             [prefix group])))

(def prefix->class
  "Convert a `prefix` to a CSS class."
  (invert-map
    {"dannet"  #{'dn 'dnc 'dns 'dnt 'dnp}
     "w3c"     #{'dcat 'foaf 'owl 'rdf 'rdfs 'skos 'svs}
     "meta"    #{'cc 'dc 'dc11 'vann 'schema}
     "ontolex" #{'ontolex 'lexinfo 'lime 'marl 'olia 'pmo 'pmofn 'frame}
     "wordnet" #{'wn}}))

(def uri-parts
  "Splits a URI into [uri before-path protocol domain path]."
  #"((https?)://([^/]+))(.*)")

(defn uri->path
  "Remove every part of the `uri` aside from the path."
  [uri]
  (when-let [[_ _ _ _ path] (re-matches uri-parts uri)]
    path))

(defn uri->rdf-resource
  "Surround `uri` with < and > to indicate that it is an RDF resource."
  [uri]
  (str "<" uri ">"))

;; The named graphs of the dataset, as theophrastus/named-graph takes them.
;; Each graph has the URI of the namespace whose data it holds.
(def dn-graph (uri->rdf-resource dn-uri))
(def oewn-graph (uri->rdf-resource oewn-uri))
(def oewn-extension-graph (uri->rdf-resource oewn-extension-uri))
(def ili-graph (uri->rdf-resource ili-uri))
(def dds-graph (uri->rdf-resource dds-uri))
(def cor-graph (uri->rdf-resource cor-uri))
(def cor-sem-graph (uri->rdf-resource cor-sem-uri))
(def framenet-graph (uri->rdf-resource framenet-uri))

(defn kw->rdf-resource
  [kw]
  (some-> (kw->uri kw)
          (uri->rdf-resource)))

(defn rdf-resource?
  "Is `s` an RDF resource string, i.e. an absolute IRI in angle brackets?
  Theophrastus has the same rule for the literals that it reads, so a
  literal such as \"<b>bold</b>\" isn't one."
  [s]
  (term/iri-string? s))

(defn resource?
  "Is `x` a reference to a resource, i.e. a keyword or RDF resource string?"
  [x]
  (or (keyword? x) (rdf-resource? x)))

(defn normalize-rdf-resource
  "Remove trailing separator from `rdf-resource`."
  [rdf-resource]
  (if (rdf-resource? rdf-resource)
    (-> (rdf-resource->uri rdf-resource)
        (remove-trailing-separator)
        (uri->rdf-resource))
    rdf-resource))

(defn qname?
  "Is `s` a QName?"
  [s]
  (and (string? s)
       (re-matches #"[^:/]+\:[^:/]+" s)))

(defn url-encode
  "Percent-encode `s` the way JavaScript's encodeURIComponent does.

  Every character except A-Z, a-z, 0-9 and !'()*_~.- becomes its UTF-8 bytes
  as %XX, so the backend and the frontend produce the same URLs."
  [s]
  (when s
    #?(:clj  (str/replace s #"[^A-Za-z0-9!'()*_~.-]+"
                          (fn [match]
                            (->> (.getBytes ^String match "UTF-8")
                                 (map #(format "%%%02X" (bit-and % 0xff)))
                                 (str/join))))
       :cljs (js/encodeURIComponent s))))

(defn resolve-href
  "Given a namespaced `kw`, resolve the href for the resource."
  [kw]
  (let [prefix (symbol (namespace kw))]
    (if (get internal-prefixes prefix)
      (str (-> prefix schemas :uri uri->path) (name kw))
      (-> (str dannet-root "external/"
               (url-encode (namespace kw)) "/" (url-encode (name kw)))
          (uri->path)))))

(defn prefix->rdf-resource
  [prefix]
  (let [schemas' (assoc schemas 'oewn oewn-extension)]
    (-> schemas' prefix :resource)))

(def rdf-resource->prefix
  "Map from dataset RDF resource, e.g. \"<https://ordregister.dk>\", to its
  prefix. Useful when the resource URI doesn't share a namespace with the
  resources of the dataset itself (as is the case for e.g. COR)."
  (into {}
        (keep (fn [[prefix {:keys [resource]}]]
                (when resource
                  [resource prefix])))
        schemas))

(defn dataset-uri
  "Prepare a download URL for the dataset defined by `prefix` in specified
  `type` and of a possible `variant`."
  [type prefix & [variant]]
  (assert (get-in schemas [prefix :download type (or variant :default)]))
  (str export-root type "/" prefix (when variant
                                     (str "?variant=" variant))))

(defn schema-uri
  "The download URL of the schema registered at `prefix`, e.g.
  https://wordnet.dk/schema/dns."
  [prefix]
  (assert (get-in schemas [prefix :alt]))
  (str schema-root prefix))

(def external-path
  (str (uri->path dannet-root) "external"))

(def search-path
  (str (uri->path dannet-root) "search"))

(def markdown-path
  (str (uri->path dannet-root) "page/:document"))

(def sparql-path
  (str (uri->path dannet-root) "sparql"))

(def metadata-path
  (str (uri->path dannet-root) "metadata"))

(def relations-path
  (str (uri->path dannet-root) "relations"))

(def changes-path
  (str (uri->path dannet-root) "edit/changes"))

(def check-path
  (str (uri->path dannet-root) "edit/check"))

(def load-path
  (str (uri->path dannet-root) "edit/load"))

(def ontological-types-path
  (str (uri->path dannet-root) "edit/ontological-types"))

(def synsets-path
  (str (uri->path dannet-root) "edit/synsets"))

(def words-path
  (str (uri->path dannet-root) "edit/words"))

(def entry-path
  (str (uri->path dannet-root) "edit/entry"))

(def removal-path
  (str (uri->path dannet-root) "edit/removal"))

(def references-path
  (str (uri->path dannet-root) "edit/references"))

(defn resource-path
  [rdf-resource]
  (str external-path "?subject=" (url-encode rdf-resource)))

(defn uri->dannet-path
  "Return the local path for DanNet `uri`, or nil if the URI is external."
  [uri]
  (when (or (str/starts-with? uri dannet-root)
            (str/starts-with? uri schema-root)
            (str/starts-with? uri export-root))
    (uri->path uri)))

(defn uri->internal-path
  "Ensure that an internal `uri` will point to a local path, while external URIs
  are resolved as local look-ups of external RDF resources."
  [uri]
  (or (uri->dannet-path uri)
      (resource-path (uri->rdf-resource uri))))

(comment
  (re-matches uri-parts "http://glen.dk/path/to/file")

  ;; Download links as RDF resources
  (dataset-uri "rdf" 'dn)
  (dataset-uri "rdf" 'dn "merged")
  (dataset-uri "rdf" 'dn "asdads")                          ; should throw
  (schema-uri 'dns)
  (schema-uri 'glen)
  #_.)
