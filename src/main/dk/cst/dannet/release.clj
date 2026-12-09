(ns dk.cst.dannet.release
  "The DanNet release versions and the on-disk bootstrap layout keyed on them.

  Kept free of DanNet dependencies since it is required from both ends of the
  namespace graph: db.query and db.bootstrap.* consume `from`, while db.export.*
  and the dataset metadata consume `to`."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]))

(def from
  "The previous formal release the database is bootstrapped from. The files in
  its version-dir must match it precisely, and it decides which release
  downloads/fetch-bootstrap-datasets! pulls from GitHub."
  "2026-10-02")

(def to
  "The version being produced. Between releases it equals `from`, and a
  database built from source then holds that release. Setting it to a new
  version is what produces a release (see `between-releases?`)."
  "2026-10-02")

(def between-releases?
  "Whether no release is being produced, i.e. `to` equals `from`. A build
  then makes none of the changes of the next release."
  (= from to))

(def changes
  "Where the changes of the version being produced are: the merged file of
  the changes repository (see dk.cst.dannet.change.repository).

  Only the build of a release reads the file. It is in the checkout of the
  repository beside the code while the repository is private. It then
  becomes an address at a commit, which the build keeps a copy of on disk."
  "../DanNet-changes/merged.edn")

(def cor-version
  "The COR₁ edition the cor: graph is built from; named in the source file
  fetched from https://ordregister.dk/files/."
  "1.5.1.0")

(def cor-ext-version
  "The COR.EXT edition the cor: graph is built from, versioned separately
  from COR₁."
  "1.0")

(def cor-sem-version
  "The COR.SEM edition the cor-sem: graph is built from; named in the source
  file fetched from https://ordregister.dk/files/."
  "1.0")

(def premon-version
  "The PreMOn dataset release the framenet graph is built from; named in the
  source file fetched from https://premon.fbk.eu/download.html."
  "2018a")

(def oewn-version
  "The Open English WordNet edition the OEWN graph is imported from; named in
  the source file fetched from https://en-word.net/."
  "2025")

(def bootstrap-root
  "Parent of the version-named bootstrap directories."
  "bootstrap/from")

(def indegrees-filename
  "Filename of the synset-indegree cache, which ships as a release asset and so
  appears both among the bootstrap input files and among the export artifacts."
  "synset-indegree.edn")

(defn version-dir
  "The bootstrap directory holding the input files for release `v`, given either
  as a bare version or as a GitHub tag.

  Naming the directory after the release is also what keeps the databases
  distinct: ->dannet hashes the input File paths, so the version in the path is
  what makes db-name version-specific."
  [v]
  (io/file bootstrap-root (cond-> v (str/starts-with? v "v") (subs 1))))
