(ns dk.cst.dannet.change.repository
  "The jobs of the repository that holds the change files of the next
  release, apart from the code (see doc/editor-phase-3-direction.md).

  A change file is proposed there as a pull request. The check job asks a
  DanNet site whether the file can be merged. Once it is merged, the accept
  job gives its new entries their permanent IDs, and the merge job writes
  every merged change as one file, which an editor and a check start from.

  The repository names a commit of this code and runs the jobs with
  clojure -X, so each job is a function of one map. A file can come from
  anyone, so a job that fails says why in one line and exits with a status
  of 1 (see job)."
  (:require [clojure.java.io :as io]
            [clojure.string :as str]
            [dk.cst.dannet.change :as change]
            [dk.cst.dannet.prefix :as prefix])
  (:import [java.io File]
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
  "The changes of the change `file`. Throws when it isn't a change file,
  with a message that names the file."
  [file]
  (or (:changes (change/read-file (slurp file)))
      (throw (ex-info (str file " isn't a change file") {:file file}))))

(defn merged
  "The changes of every change file in `dir`, in the order of the file
  names, as one vector."
  [dir]
  (into [] (mapcat file-changes) (change-files dir)))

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
        older (filter #(str/ends-with? (.getName ^File %) ".edn")
                      (file-seq (io/file kept)))]
    (doall
      (for [file  files
            :let  [text (slurp file)]
            :when (seq (change/temporary-ids (file-changes file)))]
        (let [others (remove #{file} (concat older files))
              taken  (change/taken (apply str (map slurp others)))]
          (spit file (change/accept text taken))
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
  without a check is a map of the :status and the :body."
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
        (select-keys response [:status :body :unreachable])))))

(defn check-problems
  "What in the `answer` of a check stops its changes from being merged, as
  texts: a change that can't be made, a broken rule, or a site that gave
  no answer. A rule that only warns stops nothing."
  [{:keys [error change results refused status unreachable] :as answer}]
  (let [text #(if (set? %) (str/join " / " (sort (map str %))) (str %))]
    (cond
      error [(str error (when change (str ": " (pr-str change))))]
      refused [(str "The site refused the check: " (name refused))]
      unreachable [(str "The site gave no answer: " unreachable)]
      status [(str "The site answered with the status " status)]
      :else (for [{:keys [severity focus-node message]} results
                  :when (= severity :sh/Violation)]
              (str (if (keyword? focus-node)
                     (prefix/kw->qname focus-node)
                     (str focus-node))
                   ": " (text message))))))

(defn proposal
  "What the name of the change `file` and the check of the site at `url`
  say about merging the file into the directory `dir`, on top of the
  changes that are merged there: a map of the :problems that stop it, as
  texts, and the numbers of its :changes, of the :merged changes before
  them and of the :warnings."
  [dir file url]
  (let [others  (remove #(= (.getName ^File %) (.getName (io/file file)))
                        (change-files dir))
        base    (into [] (mapcat file-changes) others)
        changes (:changes (change/read-file (try
                                              (slurp file)
                                              (catch Exception _))))
        answer  (when changes
                  (ask url base changes))]
    {:problems (concat (name-problems dir file)
                       (if answer
                         (check-problems answer)
                         ["The file isn't a change file."]))
     :changes  (count changes)
     :merged   (count base)
     :warnings (count (filter #(= (:severity %) :sh/Warning)
                              (:results answer)))}))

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
  "Check the change :file that is proposed for the directory :dir (see
  proposal), with the check of the site at :url. Prints what stops it from
  being merged, as errors of a GitHub workflow.

  Without a :url, the site is the one that the environment variable
  CHECK_URL names, which a run on your own computer sets, or else
  wordnet.dk."
  [{:keys [file dir url]
    :or   {dir "changes"
           url (or (System/getenv "CHECK_URL")
                   "https://wordnet.dk/dannet/edit/check")}}]
  (job
    #(let [file (str file)
           {:keys [problems changes merged warnings]}
           (proposal (str dir) file url)]
       (println (str "Changes: " changes ". Merged before them: " merged
                     ". Warnings: " warnings "."))
       (doseq [problem problems]
         (println (str "::error file=" file "::" problem)))
       (when (seq problems)
         (System/exit 1)))))

(defn accept
  "Give the change files in the directory :dir that are merged their
  permanent IDs (see accept-files!), with the files of earlier releases in
  the directory :kept, and print the files that were rewritten."
  [{:keys [dir kept]
    :or   {dir  "changes"
           kept "released"}}]
  (job #(doseq [file (accept-files! (str dir) (str kept))]
          (println "Accepted" (str file)))))

(defn merge-file
  "Write every change of the directory :dir as the one file :out, which an
  editor and a check start from."
  [{:keys [dir out]
    :or   {dir "changes"
           out "merged.edn"}}]
  (job #(spit (str out) (str (change/file-text (merged (str dir))) "\n"))))
