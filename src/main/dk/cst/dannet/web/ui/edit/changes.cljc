(ns dk.cst.dannet.web.ui.edit.changes
  "The list of the pending changes of an editor (see dk.cst.dannet.change),
  by the resource that each change is made to.

  A value is shown as its field shows it, in the tint of its change, with a
  button that undoes the change or takes an added value away. A new entry
  and an entry that is removed as a whole are each one change, with one
  button for the whole entry. A blank node that the changes add or remove
  has one button in the same way.

  A check asks the server what the shapes say about the changes, and each
  result is shown with the resource or the row that it is about. The changes
  can be saved as a change file, and a change file can be loaded, which adds
  its changes to the list.

  Above the controls, the page says what the changes build on and how many
  are pending (see facts). The merged files of the site are listed at the
  end of the page (see merged-file-list)."
  (:require [clojure.string :as str]
            [rum.core :as rum]
            [dk.cst.dannet.change :as change]
            [dk.cst.dannet.entry :as entry]
            [dk.cst.dannet.prefix :as prefix]
            [dk.cst.dannet.web.app :as app]
            [dk.cst.dannet.web.i18n :as i18n]
            [dk.cst.dannet.web.ui.edit.control :as control]
            [dk.cst.dannet.web.ui.edit.entry :as entry-field]
            [dk.cst.dannet.web.ui.edit.node :as node]
            [dk.cst.dannet.web.ui.edit.row :as row]
            [dk.cst.dannet.web.ui.edit.session :as session]
            [dk.cst.dannet.web.ui.edit.value :as value]
            #?(:clj  [dk.cst.dannet.web.ui.error :as error]
               :cljs [dk.cst.dannet.web.ui.error :as error :include-macros true])
            [dk.cst.dannet.web.ui.rdf :as rdf]))

(defn- subjects
  "The subjects of the triples of the pending `changes`, in the order of
  their first change."
  [changes]
  (distinct (for [{:keys [retract add]} changes
                  [s] (concat retract add)]
              s)))

(defn- rows
  "The rows of the subject `s` in the list of the pending `changes`: a map
  for each property that they change, of the :subject, the :property and
  its :fields (see row/fields). The row of a blank node in `nodes` also has
  the :holder, the property of its resource that holds the node.

  The field of a blank node that the changes add or remove has the :rows of
  the node itself, without a :holder."
  [changes nodes s]
  (for [p    (sort (change/changed-properties changes s))
        :let [{:keys [retracted]} (change/property-changes changes s p)
              fields (for [{:keys [value] :as field}
                           (row/fields changes s [p]
                                       (map #(vector p %)
                                            (sort-by str retracted)))]
                       (if (contains? nodes value)
                         (assoc field :rows (map #(dissoc % :holder)
                                                 (rows changes nodes value)))
                         field))]
        :when (seq fields)]
    (cond-> {:subject s :property p :fields fields}
      (contains? nodes s) (assoc :holder (get-in nodes [s :property])))))

(defn sections
  "The sections of the list of the pending `changes`, one for each resource
  that they are made to, in the order of their first change: maps of the
  :resource and its :rows (see rows).

  A change to a blank node in `nodes`, the places of the blank nodes of the
  session, is listed under the resource that holds the node: in rows of its
  own, or in the field of the node when the changes add or remove the node
  itself. A resource whose changes cancel each other out is left out."
  [changes nodes]
  (let [resource-of #(get-in nodes [% :subject] %)
        ss          (subjects changes)
        linked      (into #{}
                          (for [{:keys [retract add]} changes
                                [_ _ o]               (concat retract add)
                                :when                 (contains? nodes o)]
                            o))]
    (for [resource (distinct (map resource-of ss))
          :let     [rows (mapcat #(rows changes nodes %)
                                 (filter #(and (= resource (resource-of %))
                                               (not (linked %)))
                                         ss))]
          :when    (seq rows)]
      {:resource resource :rows rows})))

(defn row-problems
  "The `results` of a check that are about the `row` of the `resource` (see
  sections): those whose path is the property of the row or, for the row of
  a blank node, the property that holds the node."
  [results resource {:keys [holder property] :as row}]
  (filter (fn [{:keys [focus-node path]}]
            (and (= focus-node resource)
                 (= path (or holder property))))
          results))

(defn section-problems
  "The `results` of a check that are about the `resource` of a section and
  none of its `rows`, e.g. the result of a rule about several of its values."
  [results resource rows]
  (remove (fn [{:keys [focus-node] :as result}]
            (or (not= focus-node resource)
                (some #(seq (row-problems [result] resource %)) rows)))
          results))

(defn other-problems
  "The `results` of a check that are about none of the `sections` of the
  pending changes, by the resource that each is about. A change can break a
  rule of a resource that it only points to, e.g. a sense that a synset no
  longer has."
  [results sections]
  (->> (remove (comp (set (map :resource sections)) :focus-node) results)
       (group-by :focus-node)))

(defn check!
  "Ask the server what the shapes say about the pending changes in `opts`,
  sent as they are submitted (see change/submission), and keep the answer as
  the :check of the session. The labels of the resources that it is about
  are kept too, since a change can break a rule of a resource that it
  doesn't name.

  An answer is dropped when the changes have changed in the meantime."
  [{:keys [changes nodes] :as opts}]
  #?(:cljs
     (let [answer! (fn [check]
                     (app/clear-current-fetch prefix/check-path)
                     (when (= changes (:changes @app/session))
                       (swap! app/session assoc :check check)))]
       (swap! app/session assoc :check {:running? true})
       (-> (app/fetch! prefix/check-path
                       {:method       :post
                        :content-type :edn
                        :body         (change/submission changes nodes)})
           (.then (fn [response]
                    (let [{:keys [check entities]}
                          (get-in response [:body :data])]
                      (session/remember-labels!
                        (entry-field/entity-labels opts entities))
                      ;; a refusal of the rate limit has no check
                      (answer! (or check {:failed? true})))))
           (.catch #(answer! {:failed? true}))))))

(defn problem-details
  "The facts of a check `result` as lines of text for a reader with
  `languages`: the rule that is broken, the property that it is about and
  the value that breaks it, when the result has them."
  [languages {:keys [source-shape path value] :as result}]
  (let [text  #(cond
                 (keyword? %) (prefix/kw->qname %)
                 (i18n/lang %) (str (pr-str (str %)) "@" (i18n/lang %))
                 :else (pr-str %))
        lines [[(i18n/da-en languages "Regel" "Rule")
                (some-> source-shape text)]
               ;; a longer path is a string of SPARQL syntax with full IRIs
               [(i18n/da-en languages "Egenskab" "Property")
                (if (keyword? path)
                  (text path)
                  (some-> path
                          (str/replace #"<[^>]+>"
                                       #(or (some-> (prefix/->resource %)
                                                    (text))
                                            %))))]
               [(i18n/da-en languages "Værdi" "Value")
                (some-> value text)]]]
    (str/join "\n" (for [[label s] lines
                         :when s]
                     (str label ": " s)))))

(defn problem
  "The message of a check `result` in the language of a reader with
  `languages`, as an error or as a warning (see error/message). It opens to
  show the facts of the result (see problem-details).

  With `n`, the message stands for the results of that many resources, so
  it says the number and has no facts of one result."
  [languages {:keys [severity message source-shape] :as result} & [n]]
  (let [warning? (= severity :sh/Warning)
        text     (i18n/select-label languages message)]
    (-> (error/message
          (if warning? :warning :error)
          [:<>
           [:strong (if warning?
                      (i18n/da-en languages "Advarsel: " "Warning: ")
                      (i18n/da-en languages "Fejl: " "Error: "))]
           ;; a message without a language tag is in English
           [:span {:lang (or (i18n/lang text) "en")} (str text)]
           (when n
             (str " " (i18n/da-en languages "Ressourcer" "Resources")
                  ": " n))]
          (when-not n
            (not-empty (problem-details languages result))))
        (update 1 assoc :key (str source-shape text)))))

(defn fetch-references!
  "Ask the server how many triples point to each of the resources `ids`,
  which the pending changes in `opts` unreference, and keep the answer as
  the :references of the session: the :ids that it is about, and the
  :counts, a map of a resource to a map of a property to a number. The
  labels of the properties are kept too.

  A request that is ended, e.g. by leaving the page, is made again the next
  time. One that fails isn't, so the list goes without the counts."
  [opts ids]
  #?(:cljs
     (let [qnames (map prefix/kw->qname (sort ids))
           url    (str prefix/references-path "?ids="
                       (js/encodeURIComponent (str/join "," qnames)))
           ;; an answer is dropped when the changes have changed
           same?  #(= ids (get-in @app/session [:references :ids]))]
       (swap! app/session assoc :references {:ids ids})
       (-> (app/fetch! url)
           (.then (fn [response]
                    (let [{:keys [references entities]}
                          (get-in response [:body :data])]
                      ;; an ended request is cleared by what ended it
                      (when response
                        (app/clear-current-fetch url))
                      (session/remember-labels!
                        (entry-field/entity-labels opts entities))
                      (cond
                        (not (same?)) nil
                        (nil? response) (swap! app/session dissoc :references)
                        :else (swap! app/session assoc-in
                                     [:references :counts] references)))))
           (.catch #(app/clear-current-fetch url))))))

(def look-up-references
  "A mixin that asks the server how many references there are to what the
  pending changes unreference, since they aren't in the changes, and asks
  again when the changes unreference something else."
  (let [look! (fn [state]
                (let [[{:keys [changes references] :as opts}] (:rum/args state)
                      ids (change/unreferenced changes)]
                  (when (and (seq ids) (not= ids (:ids references)))
                    (fetch-references! opts ids)))
                state)]
    {:did-mount  look!
     :did-update look!}))

(defn focus-status!
  "Move the focus to the status of the list, e.g. before an edit that takes
  the button in focus away with its entry."
  []
  #?(:cljs (some-> (.querySelector js/document
                                   "article.changes [role=status]")
                   (.focus))))

(def keep-focus
  "A mixin for a value in the list of the pending changes. When the value
  goes away while the focus is in it, i.e. when its change is undone, the
  focus moves to the undo button after it in the list, else to the one
  before it, else to the status of the list."
  {:will-unmount
   (fn [state]
     #?(:cljs
        (let [focused js/document.activeElement]
          (when (.contains (rum/dom-node state) focused)
            (let [buttons (js/Array.from
                            (.querySelectorAll
                              js/document
                              "article.changes .edit-value__button"))
                  i       (.indexOf buttons focused)]
              (if-some [button (or (aget buttons (inc i))
                                   (aget buttons (dec i)))]
                (.focus button)
                (focus-status!))))))
     state)})

(defn whole?
  "Is the `resource` one change in the pending changes of `opts`, so that
  its values have no buttons of their own? A new entry is, and so is an
  entry of the data that is removed as a whole."
  [{:keys [changes] :as opts} resource]
  (or (change/temporary? resource)
      (entry/removed? changes resource)))

(rum/defc pending-value < keep-focus
  "A value of the property `p` of the subject `s` in the list of the pending
  changes to the `resource`, on a page with `opts`. The `field` is the value
  (see row/fields). Its button undoes the change, or takes an added value
  away.

  A value that replaces another is shown below it, a moved one says which
  row it has moved from or to, and a removed entry says when the whole
  entry is removed. A value of an entry that is one change has no button
  (see whole?), and a new entry as a value has the button that takes that
  entry away."
  [{:keys [languages] :as opts} resource s p
   {:keys [value status original moved-to] :as field}]
  (let [text    (value/value-text opts value)
        whole?  (whole? opts resource)
        note    (or (value/move-note opts field)
                    (when (and (= status :retracted) (not whole?))
                      (value/removed-note opts value)))
        main    (if (= status :edited)
                  [:span.edit-value__content
                   (value/value-content opts :del original "edit-value__old")
                   (value/value-content opts :ins value)]
                  (value/value-content opts (value/status-tag status) value))
        t       [s p value]
        label   (control/remove-label languages text)]
    [:li.edit-value {:class (str "edit-value--" (name status))}
     (value/with-note main note)
     (when-not whole?
       [:span.edit-value__actions
        (cond
          (and (= status :added) (change/temporary? value))
          (control/icon-button "remove" label
                               (fn [_]
                                 (focus-status!)
                                 (entry-field/discard-entry! opts value)))

          (= status :added)
          (control/icon-button
            "remove" label
            #(session/update-changes! change/without-addition t))

          :else
          (control/icon-button
            "undo"
            (control/undo-label languages (if moved-to :moved status) text)
            #(session/update-changes! change/without-triple t)))])]))

(declare changed-rows)

(rum/defc pending-node < keep-focus
  "A blank node of the property `p` in the list of the pending changes to
  the `resource`, on a page with `opts`: the values of the node as a nested
  table, with a button that takes a new node away or puts a removed one
  back. The `field` is the node (see rows). A node of an entry that is one
  change has no button (see whole?)."
  [{:keys [languages] :as opts} resource p
   {:keys [value status rows] :as field}]
  (let [removed? (= status :retracted)
        text     (node/node-text opts p (map :value (mapcat :fields rows)))
        undo!    #(session/update-changes! change/without-node value)]
    [:li.edit-value.edit-node {:class (str "edit-value--" (name status))}
     [(if removed? :del :ins) {:class "edit-value__content"}
      (if (seq rows)
        (changed-rows opts resource rows status)
        (i18n/da-en languages "Ingen værdier endnu" "No values yet"))]
     (when-not (whole? opts resource)
       [:span.edit-value__actions
        (if removed?
          (control/icon-button "undo"
                               (control/undo-label languages :retracted text)
                               undo!)
          (control/icon-button "remove"
                               (control/remove-label languages text)
                               undo!))])]))

(rum/defc changed-rows
  "A table of the `rows` of the pending changes to the `resource` (see
  sections), on a page with `opts`, with what the check said about each row.

  The rows of a blank node that the changes add or remove are a nested
  table in the field of the node, with its status as `node-status`. The
  values of such a node have no buttons of their own, since the node is
  taken away or put back as a whole."
  [{:keys [languages check] :as opts} resource rows node-status]
  [:table.attr-val (when node-status {:class "attr-val--nested"})
   [:colgroup
    [:col {:aria-label (i18n/da-en languages "RDF-præfix" "RDF prefix")}]
    [:col {:aria-label (i18n/da-en languages "Navn (nøgle)" "Name (key)")}]
    [:col {:aria-label (i18n/da-en languages "Ændring" "Change")}]]
   [:tbody
    (for [{:keys [subject holder property fields] :as row} rows]
      [:tr {:key (pr-str [subject property])}
       [:td.attr-prefix
        (rdf/prefix-badge (symbol (namespace property)))]
       [:td.attr-name
        (when holder
          [:<> (rdf/entity-link holder opts) " › "])
        (rdf/entity-link property opts)]
       [:td
        [:ul.edit-values
         (for [{:keys [value] :as field} fields
               :let [k (pr-str value)]]
           (cond
             (contains? field :rows)
             (rum/with-key (pending-node opts resource property field) k)

             node-status
             [:li (assoc (rdf/lone-value-attrs value) :key k)
              (rdf/value opts value)]

             :else
             (rum/with-key
               (pending-value opts resource subject property field)
               k)))]
        (when-not node-status
          (map #(problem languages %)
               (row-problems (:results check) resource row)))]])]])

(defn- reference-counts
  "The number of triples that point to the `resource`, which the pending
  changes in `opts` unreference, as a map of a property to a number. It is
  what the server last counted (see look-up-references), or nil when that
  count was made for other changes."
  [{:keys [changes references] :as opts} resource]
  (when (= (:ids references) (change/unreferenced changes))
    (get-in references [:counts resource])))

(rum/defc section
  "The pending changes to the `resource` as a table of its `rows` (see
  sections), on a page with `opts`, under a heading that links to the
  resource.

  A new entry has a button that takes it away as a whole. An entry that is
  removed as a whole has one that puts it back, and says how many
  references go with it once the server has counted them. A resource
  without rows only has what the check said about it (see other-problems)."
  [{:keys [languages check changes] :as opts} resource rows]
  [:section
   [:header
    [:h2 (rdf/value opts resource)]
    (rdf/uri-link resource opts)
    (cond
      (change/temporary? resource)
      (entry-field/discard-entry-button
        opts resource
        (fn [_]
          (focus-status!)
          (entry-field/discard-entry! opts resource)))

      (entry/removed? changes resource)
      (entry-field/restore-entry-button
        opts resource
        (fn [_]
          (focus-status!)
          (entry-field/restore-entry! resource))))
    (when-let [counts (reference-counts opts resource)]
      [:p.entry-references
       (i18n/da-en languages
         "Henvisninger hertil fjernes også"
         "The references to it are removed too")
       ": "
       (str/join ", " (for [[p n] (sort-by (juxt (comp - val) key) counts)]
                        (str n " × " (rdf/link-label opts p))))])]
   (map #(problem languages %)
        (section-problems (:results check) resource rows))
   (when (seq rows)
     (changed-rows opts resource rows nil))])

(rum/defc unshown
  "What stands in for the section of the `resource` when it fails to render,
  on a page with `opts`: a message and a button that takes the changes to
  the resource away. Their own buttons are in the section that failed."
  [{:keys [languages nodes] :as opts} resource]
  (let [id     (or (prefix/kw->qname resource) (str resource))
        about? (fn [_ [s]] (= resource (get-in nodes [s :subject] s)))]
    [:section
     [:header
      (error/message :error
                     (i18n/da-en languages
                       (str "Ændringerne i " id " kan ikke vises.")
                       (str "The changes to " id " can't be shown.")))
      [:button.entry-button
       {:type       "button"
        :aria-label (i18n/da-en languages
                      (str "Fjern ændringerne i " id)
                      (str "Remove the changes to " id))
        :on-click   (fn [_]
                      (focus-status!)
                      (session/update-changes! change/without-triples about?))}
       (i18n/da-en languages "Fjern ændringerne" "Remove the changes")]]]))

(defn busy-summary
  "What a reader with `languages` is told when the server had no time for
  the work."
  [languages]
  (i18n/da-en languages
    "Serveren har travlt. Prøv igen om lidt."
    "The server is busy. Try again in a moment."))

(defn- check-summary
  "What the `check` of the pending changes is doing or said, in a few words
  for a reader with `languages`, or nil before the first check."
  [languages {:keys [running? results error failed? refused] :as check}]
  (let [n-of     (fn [severity]
                   (count (filter #(= severity (:severity %)) results)))
        errors   (n-of :sh/Violation)
        warnings (n-of :sh/Warning)]
    (cond
      running? (i18n/da-en languages
                 "Tjekker ændringerne …"
                 "Checking the changes …")
      (or failed? (= refused :failed))
      (i18n/da-en languages
        "Ændringerne kunne ikke tjekkes."
        "The changes couldn't be checked.")
      (= refused :busy) (busy-summary languages)
      (= refused :too-large) (i18n/da-en languages
                               "Ændringerne fylder for meget til ét tjek."
                               "The changes are too large for one check.")
      error (i18n/da-en languages
              "En ændring kan ikke udføres på de nuværende data."
              "A change can't be made to the data as it is.")
      (nil? results) nil
      (empty? results) (i18n/da-en languages
                         "Ingen problemer fundet."
                         "No problems found.")
      :else (i18n/da-en languages
              (str errors " fejl og " warnings
                   (if (= warnings 1) " advarsel." " advarsler."))
              (str errors (if (= errors 1) " error and " " errors and ")
                   warnings (if (= warnings 1) " warning." " warnings."))))))

(defn file-name
  "The name of a change file that is saved at the `time`, an ISO text in
  UTC, e.g. 2026-12-07T1015-changes.edn. The time comes first, so that the
  files of an editor sort in the order they were saved."
  [time]
  (str (str/replace (subs time 0 16) ":" "") "-changes.edn"))

(defn pull-request-url
  "The URL of GitHub's page for a new file in the changes `repository`, with
  the `name` and the `text` of a change file filled in. Committing the file
  on that page makes a pull request. Returns nil when the URL is too long."
  [repository name text]
  (let [url (str repository "/new/main?filename=changes/" name
                 "&value=" (prefix/url-encode text))]
    ;; Someone who isn't signed in goes through GitHub's sign-in page first,
    ;; which loses the text when the URL is over about 5000 characters.
    ;; TODO: larger changes need a sign-in with GitHub in the editor (#226).
    (when (<= (count url) 4000)
      url)))

(defn load-file!
  "Add the changes of the change `file` to the pending changes, on a page
  with `opts`. The server reads the file as pending work (see
  dk.cst.dannet.db.change/pending).

  `answer!` gets what came of it: the number of changes that were :loaded,
  the :error and the :change that the server answered, why the file was
  :refused, :unusable? when the editor can't show or keep its changes (see
  session/storable?), or :failed? when the server didn't answer. A change
  that was pending already doesn't count. A file that is too large isn't
  sent."
  [opts file answer!]
  #?(:cljs
     (if (< change/max-file-bytes (.-size file))
       ;; no need to read or send what the server would refuse
       (answer! {:refused :too-large})
       (-> (.text file)
           (.then #(app/fetch! prefix/load-path
                               {:method :post :content-type :edn :body %}))
           (.then (fn [response]
                    (let [{:keys [work entities error refused] :as content}
                          (get-in response [:body :data])]
                      (app/clear-current-fetch prefix/load-path)
                      (cond
                        (and work (not (session/storable? work)))
                        (answer! {:unusable? true})

                        work (let [n      #(count (:changes @app/session))
                                   before (n)]
                               (session/remember-labels!
                                 (entry-field/entity-labels opts entities))
                               (session/add-file! work)
                               ;; the changes are then the ones of the file
                               (when (zero? before)
                                 (session/mark-saved! (.-name file)))
                               (answer! {:loaded (- (n) before)}))
                        error (answer! (select-keys content [:error :change]))
                        refused (answer! {:refused refused})
                        :else (answer! {:failed? true})))))
           (.catch #(answer! {:failed? true}))))))

(defn- load-summary
  "What came of the last change file that was loaded, the `answer` of
  load-file! with the :file name, in a few words for a reader with
  `languages`. Nil before the first file."
  [languages {:keys [file loading? loaded error change failed? refused
                     unusable?]
              :as   answer}]
  (cond
    loading? (i18n/da-en languages
               "Indlæser filen …"
               "Loading the file …")
    loaded (i18n/da-en languages
             (str loaded (if (= loaded 1) " ændring" " ændringer")
                  " er indlæst fra " file ".")
             (str loaded (if (= loaded 1) " change was" " changes were")
                  " loaded from " file "."))
    change (i18n/da-en languages
             (str "En ændring i " file " kan ikke udføres på de nuværende "
                  "data, så intet er indlæst.")
             (str "A change in " file " can't be made to the data as it "
                  "is, so nothing was loaded."))
    error (i18n/da-en languages
            (str file " er ikke en ændringsfil.")
            (str file " isn't a change file."))
    unusable? (i18n/da-en languages
                (str file " har ændringer, som editoren ikke kan vise, så "
                     "intet er indlæst.")
                (str file " has changes that the editor can't show, so "
                     "nothing was loaded."))
    (= refused :too-large)
    (let [mb (quot change/max-file-bytes (* 1024 1024))]
      (i18n/da-en languages
        (str file " fylder mere end " mb " MB og kan ikke indlæses.")
        (str file " is larger than " mb " MB and can't be loaded.")))
    (= refused :busy) (busy-summary languages)
    (or failed? refused) (i18n/da-en languages
                           (str file " kunne ikke indlæses.")
                           (str file " couldn't be loaded."))))

(defn- severity
  "How the `outcome` of a control is shown, the check or the answer about a
  loaded file: as an :error, as a :warning, or plainly, which is nil."
  [{:keys [refused failed? unusable? error results] :as outcome}]
  (cond
    (= refused :busy) :warning
    (or refused failed? unusable? error) :error
    (some #(= :sh/Violation (:severity %)) results) :error
    (seq results) :warning))

(rum/defcs controls < (rum/local nil ::outcome)
  "The controls that act on all the pending changes, on a page with `opts`,
  in one grid: the button that checks the changes, the link that saves them
  as a change file (see change/submission), and the field that loads one.
  Without `changes?` only the field is there.

  On a site with a changes repository on GitHub, a link below them starts a
  pull request with the changes, or a sentence says that they are too large
  for one (see pull-request-url).

  One status below the grid says what the last of them did, until the
  changes change. What went wrong is shown as an error or a warning (see
  error/message), which opens when the server said more about it."
  [state {:keys [languages changes nodes check repository] :as opts} changes?]
  (let [outcome (::outcome state)
        did!    (fn [m]
                  (reset! outcome (assoc m :changes (:changes @app/session))))
        ;; what was done to other changes says nothing about these
        said    (when (= changes (:changes @outcome))
                  @outcome)
        ;; a check stays in the session, so it is there on a later visit too
        action  (or (:action said) (when check :check))
        {:keys [error change] :as outcome} (case action
                                             :check check
                                             :load said
                                             nil)
        text    (case action
                  :check (check-summary languages check)
                  :load (load-summary languages said)
                  nil)
        {:keys [running?]} check]
    [:div.changes-controls
     [:div.changes-controls__grid
      (when changes?
        [:<>
         ;; a disabled button would lose the focus
         [:button {:type          "button"
                   :aria-disabled (when running? "true")
                   :on-click      #(when-not running?
                                     (did! {:action :check})
                                     (check! opts))}
          (i18n/da-en languages
            "Tjek for fejl"
            "Check for errors")]
         ;; the file is named when it is saved
         [:a {:href     (str "data:application/edn;charset=utf-8,"
                             #?(:cljs (js/encodeURIComponent
                                        (change/submission changes nodes))))
              :download ""
              :on-click #?(:clj  nil
                           :cljs #(let [name (file-name
                                               (.toISOString (js/Date.)))]
                                    (set! (.-download (.-currentTarget %)) name)
                                    (session/mark-saved! name)))}
          (i18n/da-en languages
            "Gem som fil"
            "Save as a file")]])
      ;; the label is what shows, drawn like the buttons beside it
      [:input#change-file.visually-hidden
       {:type      "file"
        :accept    ".edn"
        :on-change #?(:clj  nil
                      :cljs (fn [e]
                              (let [input (.-target e)]
                                (when-let [file (aget (.-files input) 0)]
                                  (let [of-file #(assoc % :action :load
                                                          :file (.-name file))]
                                    (did! (of-file {:loading? true}))
                                    (load-file! opts file (comp did! of-file)))
                                  ;; so that the same file can be chosen again
                                  (set! (.-value input) "")))))}]
      [:label {:for "change-file"}
       (i18n/da-en languages
         "Indlæs fra fil"
         "Load from a file")]
      (when (and changes? repository)
        (let [name #?(:clj nil :cljs (file-name (.toISOString (js/Date.))))]
          (if-some [url (pull-request-url repository name
                                          (change/submission changes nodes))]
            [:<>
             [:a.changes-controls__wide
              {:href             url
               :target           "_blank"
               :aria-describedby "pull-request-note"
               :on-click         #(session/mark-saved! name true)}
              (i18n/da-en languages
                "Opret pull request"
                "Create pull request")]
             [:p#pull-request-note.changes-controls__wide
              (i18n/da-en languages
                (str "GitHub åbner i en ny fane. Ændringerne, din "
                     "begrundelse og din GitHub-konto bliver offentlige der.")
                (str "GitHub opens in a new tab. The changes, your reason and "
                     "your GitHub account will be public there."))]]
            [:p.changes-controls__wide
             (i18n/da-en languages
               (str "Ændringerne fylder for meget til at oprette en pull "
                    "request herfra. Gem dem som fil, og ")
               (str "The changes are too large to create a pull request "
                    "from here. Save them as a file and "))
             [:a {:href (str repository "/upload/main/changes")}
              (i18n/da-en languages
                "upload filen på GitHub"
                "upload the file on GitHub")]
             "."])))]
     ;; a status is only read out when its text changes, so it has to be in
     ;; the page while it is empty
     [:div {:role "status"}
      (when text
        (if-some [kind (severity outcome)]
          (error/message kind text
                         ;; the server says why in English
                         (when change
                           [:span {:lang "en"}
                            (str error "\n" (pr-str change))]))
          [:p text]))]]))

(rum/defc problem-summary
  "What the check said about resources that no change is made to, on a page
  with `opts`, when they are too many to list: each message of the
  `results` once, with the number of resources that it is about."
  [{:keys [languages] :as opts} results]
  [:section
   [:header
    [:h2 (i18n/da-en languages "Andre ressourcer" "Other resources")]]
   (for [[_ about] (sort-by (comp - count val)
                            (group-by (juxt :severity :message) results))]
     (problem languages (first about)
              (count (distinct (map :focus-node about)))))])

(rum/defc storage-notes
  "What went wrong with the copy of the pending work in the browser's
  storage, for a page with `opts` (see session/keep-work!): the browser
  refused to store it, or an earlier copy couldn't be used and was moved
  aside. That copy has a link that downloads it and a button that deletes
  it.

  Both are a status, so that they are read out when they come up. The
  button goes away with its text, so the focus moves to the status of the
  list first."
  [{:keys [languages not-stored? unusable] :as opts}]
  [:div.changes-notes
   [:div {:role "status"}
    (when not-stored?
      (error/message :warning
                     (i18n/da-en languages
                       (str "Ændringerne kunne ikke gemmes i browseren, så "
                            "de forsvinder, når siden lukkes.")
                       (str "The changes couldn't be stored in the browser, "
                            "so they will be gone when the page is closed."))))
    (when unusable
      (-> (error/message
            :warning
            (i18n/da-en languages
              (str "Ændringer, der var gemt i browseren, kunne ikke bruges og "
                   "er lagt til side.")
              (str "Changes that were stored in the browser couldn't be used "
                   "and were set aside.")))
          (update 1 assoc :id "unusable-changes")))]
   (when unusable
     [:p
      [:a {:href             (str "data:application/edn;charset=utf-8,"
                                  #?(:cljs (js/encodeURIComponent unusable)))
           :download         "dannet-changes.edn"
           :aria-describedby "unusable-changes"}
       (i18n/da-en languages "Gem dem som fil" "Save them as a file")]
      [:button {:type             "button"
                :aria-describedby "unusable-changes"
                :on-click         #(do (focus-status!)
                                       (session/delete-unusable!))}
       (i18n/da-en languages "Slet dem" "Delete them")]])])

(defn count-text
  "The number `n` of changes in words, for a reader with `languages`."
  [languages n]
  (case n
    0 (i18n/da-en languages "Ingen ændringer" "No changes")
    1 (i18n/da-en languages "1 ændring" "1 change")
    (i18n/da-en languages (str n " ændringer") (str n " changes"))))

(rum/defc facts
  "What the pending changes in `opts` build on and how many they are, as
  three facts in a grid above the controls: the release of the site, the
  number of changes that are merged since, and the number that are pending.

  The pending number is a status, so that an undo is read out, and it can
  take the focus when the last change is undone. It says whether the changes
  are saved as a file or opened on GitHub (see session/mark-saved!)."
  [{:keys [languages changes release merged-files on-github?] :as opts}]
  [:dl.changes-facts
   [:div
    [:dt (i18n/da-en languages "Udgivelse" "Release")]
    [:dd (or release "–")]]
   [:div
    [:dt (i18n/da-en languages "Flettet siden" "Merged since")]
    [:dd (count-text languages (reduce + (map :changes merged-files)))]]
   [:div
    [:dt (i18n/da-en languages "Ventende" "Pending")]
    [:dd
     [:span {:role "status" :tab-index -1}
      ;; TODO: this counts edits and not the changes as they are submitted,
      ;; so a new word with a part of speech counts as two.
      (count-text languages (count changes))
      (when (seq changes)
        ;; a line break comes before these words, and not inside them
        [:<> ", "
         [:span.changes-facts__saved
          (cond
            (not (session/saved? opts)) (i18n/da-en languages
                                          "ikke gemt som fil"
                                          "not saved as a file")
            on-github? (i18n/da-en languages
                         "åbnet på GitHub"
                         "opened on GitHub")
            :else (i18n/da-en languages
                    "gemt som fil"
                    "saved as a file"))]])]]]])

(defn discard-button
  "A button that removes all pending changes from the list, for a reader
  with `languages`. The text with the id `described-by` says why."
  [languages described-by]
  [:button {:type             "button"
            :aria-describedby described-by
            ;; the button goes away, so the status of the list gets the
            ;; focus first
            :on-click         #(do (focus-status!)
                                   (session/discard-work!))}
   (i18n/da-en languages "Ryd listen" "Clear the list")])

(rum/defc merged-notes
  "What a reader of the page with `opts` has to know about the merged
  changes of the site, each as a warning.

  One says that the file which the pending changes were saved as is merged
  (see session/merged-file), with a button on its line that removes the
  changes from the list. The other says that the site couldn't load its
  merged file, and opens to show why."
  [{:keys [languages merged-files merged-problem] :as opts}]
  (let [file (session/merged-file opts merged-files)]
    (when (or file merged-problem)
      [:div.changes-notes
       (when file
         (error/message
           :warning
           [:<>
            [:span#merged-file
             (i18n/da-en languages
               (str "Filen " file " er flettet, så dens ændringer er i data "
                    "nu.")
               (str "The file " file " is merged, so its changes are in the "
                    "data now."))]
            (discard-button languages "merged-file")]))
       (when merged-problem
         (error/message
           :warning
           (i18n/da-en languages
             (str "Filen med flettede ændringer kunne ikke indlæses, så "
                  "siden viser dem fra før.")
             (str "The file of merged changes couldn't be loaded, so the site "
                  "shows the ones from before."))
           ;; the server says why in English
           [:span {:lang "en"} merged-problem]))])))

(rum/defc merged-file-list
  "The merged files of the site in `opts`, each with the number of its
  changes, as a list that opens at the end of the page. Nothing when the
  site has none.

  The list has a button that removes the pending changes, for a file that
  was renamed before it was merged (see merged-notes)."
  [{:keys [languages changes merged-files] :as opts}]
  (when (seq merged-files)
    [:footer.changes-notes
     [:details
      [:summary (i18n/da-en languages "Flettede filer" "Merged files")]
      [:ul
       (for [{:keys [name changes]} merged-files]
         [:li {:key name} name " (" changes ")"])]
      (when (and (seq changes)
                 (not (session/merged-file opts merged-files)))
        [:<>
         [:p#renamed-file
          (i18n/da-en languages
            (str "Er din fil blandt dem under et andet navn, er dens "
                 "ændringer en del af data nu.")
            (str "If your file is among them under another name, its "
                 "changes are part of the data now."))]
         (discard-button languages "renamed-file")])]]))

(rum/defc changes-list < look-up-references
  "The pending changes in `opts`, by the resource that each is made to,
  below the facts about them and the controls that act on them all (see
  facts and controls)."
  [{:keys [changes nodes check] :as opts}]
  (let [sections (sections changes nodes)
        others   (other-problems (:results check) sections)]
    [:<>
     (facts opts)
     (controls opts (boolean (seq sections)))
     (storage-notes opts)
     (merged-notes opts)
     (when (seq sections)
       [:<>
        ;; a section that fails to render doesn't take the page with it
        (for [{:keys [resource rows]} sections]
          (rum/with-key (error/try-render (section opts resource rows)
                                          (unshown opts resource))
                        (str resource)))
        ;; a removal can leave thousands of resources with the same
        ;; problem, so more than a few are summed up by message
        (if (<= (count others) 20)
          (for [resource (keys others)]
            (rum/with-key (error/try-render (section opts resource nil))
                          (str resource)))
          (problem-summary opts (mapcat val others)))])
     (merged-file-list opts)]))

(rum/defc page
  "The page of the pending changes of an editor, with `opts`. The changes
  are in the browser, with the :labels of their resources, so the page has
  no data of its own. A new entry has its label in the changes themselves."
  [{:keys [languages labels changes edit-rules] :as opts}]
  [:article.changes
   [:header.page-header
    [:h1 (i18n/da-en languages "Ændringer" "Changes")]]
   (changes-list
     (->> (entry/labels changes (:derived-labels edit-rules))
          (merge labels)
          (assoc opts :k->label)))])
