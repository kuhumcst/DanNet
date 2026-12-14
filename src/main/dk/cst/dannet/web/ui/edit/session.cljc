(ns dk.cst.dannet.web.ui.edit.session
  "What edit mode keeps in the session of the user (see the default-state of
  dk.cst.dannet.web.app): whether it is on, the pending changes, and the
  places and the labels that go with the changes.

  The changes, the places and the labels are the pending work of an editor,
  with the changes as they were last saved as a file and the name of that
  file.
  The browser's storage holds a copy of it, so that the work is still there
  when the page is loaded again or opened in another tab (see keep-work!)."
  (:require [taoensso.telemere :as t]
            [dk.cst.dannet.change :as change]
            [dk.cst.dannet.web.app :as app]))

(defn toggle-edit-mode!
  "Toggle the `:edit-mode` cookie and load the page again. The server answers
  from the release with the merged changes on top in edit mode, and from the
  release otherwise."
  []
  #?(:cljs (.then (app/update-cookie! :edit-mode not)
                  #(when % (app/reload-page!)))))

(defn toggle-editor!
  "Toggle the `:show-editor` cookie, which says whether this browser shows
  the editor. Turning the editor off turns edit mode off too, since only a
  browser that shows the editor can be in edit mode."
  []
  #?(:cljs (do
             (when (:edit-mode @app/session)
               (app/update-cookie! :edit-mode (constantly false)))
             (app/update-cookie! :show-editor not))))

(defn remember-node!
  "Keep the `place` of the blank node with the `label` in the session. A
  change to the node is located by it when the changes are submitted (see
  change/locate-nodes)."
  [label place]
  (swap! app/session assoc-in [:nodes label] place))

(defn remember-labels!
  "Keep the labels in `k->label`, a map of a resource to its label, in the
  session, so that another page can show the resources."
  [k->label]
  (swap! app/session update :labels merge k->label))

(defn update-changes!
  "Apply `f` to the pending changes of the session and `args`, e.g. a
  function of dk.cst.dannet.change and a triple."
  [f & args]
  ;; a check of other changes says nothing about these
  (swap! app/session #(-> (apply update % :changes f args)
                          (dissoc :check))))

(defn work
  "The pending work in `session`: its changes, with the places and the labels
  that go with them, the changes that were last saved as a file, the name
  of that file and whether it was opened on GitHub."
  [session]
  (select-keys session [:changes :nodes :labels :saved :saved-as :on-github?]))

(defn saved?
  "Are the pending changes in `session` the ones that were last saved as a
  file? An edit that is undone again leaves them saved."
  [{:keys [changes saved] :as session}]
  (= changes saved))

(defn mark-saved!
  "Keep the pending changes of the session as the ones that are saved as
  the file with the `name`. With `on-github?`, the file was opened on GitHub
  as a new file and not saved by the browser."
  ([name]
   (mark-saved! name false))
  ([name on-github?]
   (swap! app/session #(assoc % :saved (:changes %)
                                :saved-as name
                                :on-github? on-github?))))

(defn merged-file
  "The name of the file that the pending changes in `session` were saved
  as, when it is one of the `merged-files` of the site and a change that
  was saved in it is still pending. Nil otherwise.

  The changes of such a file are part of the data now. While they are also
  pending, a new entry of the file shows twice, and saving the changes
  would make it twice."
  [{:keys [changes saved saved-as] :as session} merged-files]
  (when (and (some (set saved) changes)
             (some #(= saved-as (:name %)) merged-files))
    saved-as))

(defn add-file!
  "Add the `loaded` work of a change file to the pending work of the
  session, after its own (see change/with-file)."
  [loaded]
  ;; a check of other changes says nothing about these
  (swap! app/session #(-> (merge % (change/with-file (work %) loaded))
                          (dissoc :check))))

(def version
  "The version of the form that the pending work is stored in. It has to go
  up when the changes, the places or the labels change form, so that an
  older text isn't taken for a current one."
  1)

(defn work->text
  "The pending `work` as the EDN text that the browser stores, or nil when
  it has no changes."
  [work]
  (when (seq (:changes work))
    (pr-str (assoc work :version version))))

(defn usable?
  "Can the editor show the pending `work`? Its :changes have to be a vector
  of changes with sets under their keys. A change may have the two problems
  that a blank node named by its label gives, and no other (see
  change/problems). Each resource and property has a prefix, and each blank
  node has a place in the :nodes.

  A change file can also name an IRI in angle brackets, which the editor
  has no way to show as a subject, a property or a resource to unreference."
  [{:keys [changes nodes] :as work}]
  (and (vector? changes)
       (every? (fn [change]
                 (and (every? (comp #{:blank-node :unlinked-node} :problem)
                              (change/problems change))
                      (every? set? (vals change))
                      (every? keyword? (:unreference change))
                      (every? (fn [[s p]]
                                (and (keyword? p)
                                     (or (keyword? s) (some? (get nodes s)))))
                              (mapcat change [:retract :add]))))
               changes)))

(defn text->work
  "The pending work in the stored `text`, or nil when the text can't be
  used: it isn't EDN, another version of the editor wrote it, or what it
  holds isn't pending work (see usable?). A page then never draws from a
  broken text."
  [text]
  (let [stored (change/try-read text)
        {:keys [nodes labels saved-as]} (when (map? stored) stored)]
    (when (and (= version (:version stored))
               (every? #(or (nil? %) (map? %)) [nodes labels])
               (or (nil? saved-as) (string? saved-as))
               (usable? stored))
      (work stored))))

(defn storable?
  "Does the pending `work` come back as it is from the text that the browser
  stores? Work that doesn't can't be used on the next page (see text->work),
  e.g. that of a change file with a number that the browser can't hold."
  [{:keys [changes] :as work}]
  (or (empty? changes)
      (= changes (:changes (text->work (work->text work))))))

(defn with-work
  "The `session` with the `stored` work in place of its own, and with no
  work when it is nil. What the server said about the old work is dropped
  too."
  [session stored]
  (-> (merge session (work app/default-state) stored)
      (dissoc :check :references)))

(defn discard-work!
  "Remove the pending work of the session, e.g. once its changes are
  merged."
  []
  (swap! app/session with-work nil))

#?(:cljs
   (do
     (def storage-key
       "The key of the pending work in the browser's storage."
       "dannet/pending-work")

     (def unusable-key
       "The key that a stored text is moved to when it can't be used."
       (str storage-key "/unusable"))

     ;; The work that this tab last read from the storage or wrote to it.
     ;; Only other work is written or taken up.
     (defonce seen
       (atom (work app/default-state)))

     (defn- store!
       "Write the pending `work` to the browser's storage, or remove it from
       the storage when it has no changes. The session keeps whether the
       browser refused, for the page of the pending changes."
       [work]
       (reset! seen work)
       (let [refused? (try
                        (if-let [text (work->text work)]
                          (.setItem js/localStorage storage-key text)
                          (.removeItem js/localStorage storage-key))
                        false
                        (catch :default e
                          (t/log! {:level :warn :error e}
                                  "The pending changes could not be stored")
                          true))]
         (when (not= refused? (boolean (:not-stored? @app/session)))
           (swap! app/session assoc :not-stored? refused?))))

     (defn- show-unusable!
       "Put the text that was moved aside in the session, for the page of
       the pending changes."
       []
       (let [text (.getItem js/localStorage unusable-key)]
         (when (not= text (:unusable @app/session))
           (swap! app/session assoc :unusable text))))

     (defn- take-up!
       "Make the work in the browser's storage the work of the session. A
       text that can't be used is moved aside, so that the work of the
       session doesn't overwrite it. Nothing is taken up while the browser
       refuses to store, since the session is then ahead of the storage.

       It is also the listener of the events that keep-work! listens to, so
       it takes an event and ignores it."
       [& _]
       (try
         (let [text   (.getItem js/localStorage storage-key)
               stored (some-> text text->work)]
           (cond
             (:not-stored? @app/session)
             nil

             (and text (nil? stored))
             (do
               (.setItem js/localStorage unusable-key text)
               (store! (work @app/session)))

             :else
             (let [session (with-work @app/session stored)]
               (when (not= (work session) @seen)
                 (reset! seen (work session))
                 (reset! app/session session))))
           (show-unusable!))
         (catch :default e
           (t/log! {:level :warn :error e}
                   "The stored pending changes could not be read"))))))

;; TODO: a browser can empty its storage by itself, e.g. Safari after seven
;; days without a visit, and changes that weren't saved as a file are then
;; gone. A backup on the server is laid out under "Later" in
;; doc/editor-phase-3-direction.md, and isn't decided.
(defn keep-work!
  "Take up the pending work in the browser's storage, and keep the storage
  up to date with the session from now on.

  A change in the session is written to the storage. What another tab
  writes there is taken up, also when this tab is shown again, since a tab
  that was put away can miss it. The session is :kept? from then on, which
  shows the content of an editor's page (see ui/page-shell). Calling it
  again does no harm."
  []
  #?(:cljs
     (do
       (add-watch app/session ::storage
                  (fn [_ _ _ session]
                    (when (not= (work session) @seen)
                      (store! (work session)))))
       (.addEventListener js/window "storage" take-up!)
       (.addEventListener js/window "pageshow" take-up!)
       (.addEventListener js/document "visibilitychange" take-up!)
       (take-up!)
       (swap! app/session assoc :kept? true))))

(defn when-kept!
  "Call `f` once the pending work in the browser's storage is taken up (see
  keep-work!), or right away when it is already."
  [f]
  #?(:cljs
     (if (:kept? @app/session)
       (f)
       (add-watch app/session ::kept
                  (fn [_ _ _ session]
                    (when (:kept? session)
                      (remove-watch app/session ::kept)
                      (f)))))))

(defn delete-unusable!
  "Delete the text that was moved aside in the browser's storage."
  []
  #?(:cljs
     (do
       (.removeItem js/localStorage unusable-key)
       (show-unusable!))))
