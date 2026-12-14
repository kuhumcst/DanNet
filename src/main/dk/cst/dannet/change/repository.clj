(ns dk.cst.dannet.change.repository
  "The jobs of the repository that holds the change files of the next
  release, apart from the code (see doc/editor-phase-3-direction.md).

  A change file is proposed there as a pull request. The check job asks a
  DanNet site whether the file can be merged. Once it is merged, the accept
  job gives its new entries their permanent IDs and writes every merged
  change as one file, the merged file, which a site with the editor and the
  build of a release read (see merged).

  The repository names a commit of this code and runs the jobs with
  clojure -X, so each job is a function of one map. A file can come from
  anyone, so a job that fails says why in one line and exits with a status
  of 1 (see job)."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [dk.cst.dannet.change :as change]
            [dk.cst.dannet.prefix :as prefix])
  (:import [clojure.lang ExceptionInfo]
           [java.io File IOException]
           [java.net URI]
           [java.time Duration]
           [java.net.http HttpClient HttpRequest HttpRequest$BodyPublishers
                          HttpResponse HttpResponse$BodyHandlers]))

(defn change-files
  "The change files in the directory `dir`, sorted by name."
  [dir]
  (->> (.listFiles (io/file dir))
       (filter #(str/ends-with? (.getName ^File %) ".edn"))
       sort))

(defn file-changes
  "The changes of the change `file`. Throws when it isn't a change file, or
  when it or one of its changes has a key that this version of DanNet
  doesn't know (see change/assert-known), with a message that names the
  file.

  A job would write such a change without the key (see change/file-text)."
  [file]
  (or (try
        (let [changes (:changes (change/read-file (slurp file)))]
          (run! #(change/assert-known "A change" % change/change-keys) changes)
          changes)
        (catch ExceptionInfo e
          (throw (ex-info (str file ": " (ex-message e)) {:file file}))))
      (throw (ex-info (str file " isn't a change file") {:file file}))))

(defn merged
  "The change files in `dir` as one map, for the `release` that their
  changes build on.

  The map has the :release, the :files in the order of their names and the
  :changes of them all as one vector. Each file is a map of its :name and
  the number of its :changes."
  [dir release]
  (let [files   (change-files dir)
        changes (mapv file-changes files)]
    {:release release
     :files   (mapv (fn [^File file changes]
                      {:name (.getName file) :changes (count changes)})
                    files changes)
     :changes (into [] cat changes)}))

(defn merged-text
  "The `merged` map as the EDN text of a merged file, with each file and
  each change on lines of its own."
  [{:keys [release files changes] :as merged}]
  (str "{:release " (pr-str release) "\n"
       " :files   [" (str/join "\n           " (map pr-str files)) "]\n"
       " :changes\n "
       (str/replace (change/file-text changes) "\n" "\n ")
       "}"))

(defn merged-url
  "The URL of the merged file in the changes repository at `address`, on its
  default branch. Returns nil when `address` isn't a repository on GitHub,
  e.g. https://github.com/kuhumcst/DanNet-changes, as the path of a file
  isn't."
  [address]
  (when-let [[_ repository] (re-matches #"https://github\.com/([\w.-]+/[\w.-]+)"
                                        (str address))]
    (str "https://raw.githubusercontent.com/" repository "/HEAD/merged.edn")))

(defn fetch
  "The text at `url`. Throws with a message that names the URL when the
  server answers with an error, can't be reached or times out."
  [url]
  (try
    ;; A connection has no timeouts by default, so the site would wait
    ;; forever for a server that doesn't answer.
    (slurp (.getInputStream (doto (.openConnection (.toURL (URI. url)))
                              (.setConnectTimeout 10000)
                              (.setReadTimeout 20000))))
    (catch IOException e
      (throw (ex-info (str url " couldn't be fetched: " e) {:url url} e)))))

(defn read-merged
  "The merged `file` as the map that merged makes. Throws when it isn't a
  merged file, with a message that names the file: a text that isn't a map
  of changes, one without its :release or its :files, or one whose files
  have another number of changes than it holds.

  Throws too when the map or one of its :files has another key (see
  change/assert-known).

  When `file` is the address of a changes repository on GitHub, this fetches
  the repository's merged file (see merged-url)."
  [file]
  (let [merged (change/try-read (if-let [url (merged-url file)]
                                  (fetch url)
                                  (slurp file)))
        {:keys [release files changes]} (when (map? merged) merged)]
    (if (and (string? release)
             (vector? files)
             (every? #(and (string? (:name %)) (nat-int? (:changes %))) files)
             (vector? changes)
             (every? map? changes)
             (= (count changes) (reduce + (map :changes files))))
      (do
        (change/assert-known (str file) merged change/merged-keys)
        (run! #(change/assert-known (str file) % [:name :changes]) files)
        merged)
      (throw (ex-info (str file " isn't a merged file: it has to name its"
                           " :release and its :files, with the number of"
                           " :changes of each")
                      {:file file})))))

(defn places
  "A name for each change of the `merged` map, in the order of its changes:
  the name of its file and its place in that file, e.g.
  2026-12-07T1015-changes.0. A change keeps its name when another file is
  merged."
  [{:keys [files] :as merged}]
  (for [{file :name n :changes} files
        i (range n)]
    (str (str/replace file #"\.edn$" "") "." i)))

(defn newest-release
  "The name of the newest release that `kept` has a folder for, or nil when
  it has none. `kept` is the directory of the change files of earlier
  releases, so this is the release that new changes build on."
  [kept]
  (->> (.listFiles (io/file kept))
       (filter #(.isDirectory ^File %))
       (map #(.getName ^File %))
       sort
       last))

(defn accept-files!
  "Give each change file in `dir` that still has temporary IDs its
  permanent ones (see change/accept), in the order of the file names, and
  return the files that were rewritten.

  The IDs count on from the highest in the other change files of `dir` and
  of `kept`, the directory of the change files of earlier releases. Every
  accepted file stays in one of the two, so the files say which IDs are
  taken."
  [dir kept]
  (let [files (change-files dir)
        ;; the earlier releases have a folder each
        older (filter #(str/ends-with? (.getName ^File %) ".edn")
                      (file-seq (io/file kept)))]
    (doall
      (for [file  files
            :when (seq (change/temporary-ids (file-changes file)))]
        (let [others (remove #{file} (concat older files))
              taken  (change/taken (apply str (map slurp others)))]
          (spit file (change/accept (slurp file) taken))
          file)))))

(def file-name
  "The form of the name of a change file: the time that it was saved at,
  as the editor names it, and a few words."
  #"\d{4}-\d{2}-\d{2}T\d{4}-[a-z0-9-]+\.edn")

(defn name-problems
  "What is wrong with the name of the change `file` that is proposed for
  `dir`, as texts. Changes are made in the order of the file names, so a
  new file has to come after the ones that are merged."
  [dir file]
  (let [name  (.getName (io/file file))
        last' (last (remove #{name} (map #(.getName ^File %)
                                         (change-files dir))))]
    (cond-> []
      (not (re-matches file-name name))
      (conj (str "The name of the file has to be the time that it was saved"
                 " at and a few words, e.g. 2026-12-07T1015-changes.edn."))

      (and last' (neg? (compare name last')))
      (conj (str "The name of the file has to sort after " last' ", since"
                 " changes are made in the order of the names. Give it the"
                 " current time.")))))

(defn post
  "The response of the site at `url` to the EDN `body`, as a map of the
  :status, the :retry-after seconds that it asks for and the :body, read
  as EDN when it is. A site that gives no response within a few minutes,
  or can't be reached, is a map of why it is :unreachable."
  [url body]
  (try
    (let [request  (-> (HttpRequest/newBuilder (URI. url))
                       (.timeout (Duration/ofSeconds 180))
                       (.header "Content-Type" "application/edn")
                       (.header "Accept" "application/edn")
                       (.POST (HttpRequest$BodyPublishers/ofString body))
                       (.build))
          ^HttpResponse response (.send (HttpClient/newHttpClient) request
                                        (HttpResponse$BodyHandlers/ofString))
          text     (.body response)]
      {:status      (.statusCode response)
       :retry-after (some-> (.firstValue (.headers response) "Retry-After")
                            (.orElse nil)
                            (parse-long))
       :body        (or (change/try-read text) text)})
    (catch Exception e
      {:unreachable (or (ex-message e) (str e))})))

(defn ask
  "What the check of the site at `url` says about the `changes` on top of
  the `base` (see dk.cst.dannet.web.edit/check-ic). A busy site is asked
  again after the seconds that it says, three times at most. An answer
  without a check is a map of the :status, and a site that gave none is a
  map of why it is :unreachable."
  [url base changes]
  (loop [tries 3]
    (let [{:keys [status retry-after body] :as response}
          (post url (pr-str {:base base :changes changes}))]
      (cond
        (and (contains? #{429 503} status) (pos? tries))
        (do (println "The site is busy, asking again in"
                     (or retry-after 60) "seconds")
            (Thread/sleep (long (* 1000 (or retry-after 60))))
            (recur (dec tries)))

        (and (map? body) (:check body))
        (:check body)

        :else
        (select-keys response [:status :unreachable])))))

(defn result-texts
  "The `results` of a check that have the `severity`, as texts: the resource
  that each is about, and what its rule says."
  [results severity]
  (for [{:keys [focus-node message] :as result} results
        :when (= severity (:severity result))]
    (str (or (prefix/kw->qname focus-node) (str focus-node))
         ": "
         (if (set? message)
           (str/join " / " (sort (map str message)))
           (str message)))))

(defn check-problems
  "What in the `answer` of a check stops its changes from being merged, as
  texts: a change that can't be made, a broken rule, or a site that gave
  no answer. A rule that only warns stops nothing."
  [{:keys [error change results refused status unreachable] :as answer}]
  (cond
    error [(str error (when change (str ": " (pr-str change))))]
    refused [(str "The site refused the check: " (name refused))]
    unreachable [(str "The site gave no answer: " unreachable)]
    status [(str "The site answered with the status " status)]
    :else (result-texts results :sh/Violation)))

(defn proposal
  "What the name of the change `file` and the check of the site at `url`
  say about merging the file into the directory `dir`, on top of the
  changes that are merged there, as texts: a map of the :problems that stop
  it, and of the :warnings of the rules that only warn."
  [dir file url]
  (let [others  (remove #(= (.getName ^File %) (.getName (io/file file)))
                        (change-files dir))
        base    (into [] (mapcat file-changes) others)
        ;; The file is read with the code of this job before the site is
        ;; asked. A file that isn't there is no change file either.
        read    (try
                  {:changes (file-changes file)}
                  (catch ExceptionInfo e
                    {:problem (ex-message e)})
                  (catch Exception _
                    {:problem "The file isn't a change file."}))
        answer  (when-some [changes (:changes read)]
                  (ask url base changes))]
    {:problems (concat (name-problems dir file)
                       (if answer
                         (check-problems answer)
                         [(:problem read)]))
     :warnings (result-texts (:results answer) :sh/Warning)}))

(defn job
  "Call `f`, and when it throws, print why as an error of a GitHub workflow
  and exit with a status of 1. A job then fails with one line that says
  what is wrong, and not with a stack trace."
  [f]
  (try
    (f)
    (catch Exception e
      (println (str "::error::" (or (ex-message e) (str e))))
      (System/exit 1))))

(defn check
  "Check the change :file that is proposed for changes/ (see proposal), and
  print what the check says as notes of a GitHub workflow: a warning for
  each rule that only warns, and an error for each thing that stops the
  file from being merged.

  The site that checks is the one that the environment variable CHECK_URL
  names, which a run on your own computer sets, or else wordnet.dk."
  [{:keys [file]}]
  (job
    #(let [file (str file)
           url  (or (System/getenv "CHECK_URL")
                    "https://wordnet.dk/dannet/edit/check")
           {:keys [problems warnings]} (proposal "changes" file url)]
       (doseq [[kind texts] [["warning" warnings] ["error" problems]]
               text         texts]
         (println (str "::" kind " file=" file "::" text)))
       (when (seq problems)
         (System/exit 1)))))

(defn accept
  "Accept the change files that are merged, as the job of a merge does:
  give those in changes/ their permanent IDs, with the files of earlier
  releases in released/ (see accept-files!), and write them as merged.edn
  (see merged).

  The release that merged.edn names is the newest one with a folder in
  released/, so the job fails when there is none."
  [_]
  (job
    #(let [release (or (newest-release "released")
                       (throw (ex-info (str "released/ has no folder of a"
                                            " release, so merged.edn can't"
                                            " say which release its changes"
                                            " build on")
                                       {})))]
       (doseq [file (accept-files! "changes" "released")]
         (println "Accepted" (str file)))
       (spit "merged.edn"
             (str (merged-text (merged "changes" release)) "\n")))))
