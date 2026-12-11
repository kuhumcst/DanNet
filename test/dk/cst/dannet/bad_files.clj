(ns dk.cst.dannet.bad-files
  "Bad input for whatever takes a change file from outside: the reader, the
  check, the load, the jobs of the repository and the browser's storage.

  A file comes from anyone, so none of these may make anything throw. Each
  has to end in an answer that says what is wrong. The tests of each place
  go through them all.

  The files are in test/change-files, in a folder for each kind and named
  after what they are, so you can also load them in the editor by hand. The
  folder real-data has two more for that, which fit the data of DanNet. A
  text that is too large to keep as a file is made here."
  (:require [clojure.java.io :as io]))

(defn texts
  "The texts of the files in the folder `kind` of test/change-files, by the
  names of the files."
  [kind]
  (into {}
        (map (juxt #(.getName ^java.io.File %) slurp))
        (.listFiles (io/file (io/resource (str "change-files/" kind))))))

(def not-change-files
  "Texts that aren't change files."
  (assoc (texts "not-change-files")
    "nesting deeper than the reader's stack" (apply str (repeat 400000 "["))))

(def malformed
  "Texts of change files with a change of the wrong form (see
  dk.cst.dannet.change/problems)."
  (texts "malformed"))

(def odd
  "Texts of change files whose changes have the right form, with values
  that the editor never writes itself."
  (assoc (texts "odd")
    "a long text" (str "[{:add #{[:dn/word-1 :dns/x \""
                       (apply str (repeat 100000 "x"))
                       "\"]}}]")))

(def newer
  "Texts of change files from a newer version of DanNet: the file or one of
  its changes has a key that this version doesn't know. No reader may skip
  such a key, and no writer may leave it out."
  (texts "newer"))

(def not-merged-files
  "Texts that aren't merged files, with a name for each, which a site and
  the build of a release refuse (see
  dk.cst.dannet.change.repository/read-merged). A text that isn't a change
  file isn't a merged file either."
  (merge not-change-files (texts "not-merged-files")))
