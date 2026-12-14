(ns dk.cst.dannet.web.app
  "The client side of the single-page app: the user's session, navigation, and
  the transit-based fetch layer."
  (:require [clojure.string :as str]
            [taoensso.telemere :as t]
            [dk.cst.dannet.shared :as shared]
            #?(:cljs [reitit.frontend.easy :as rfe])
            #?(:cljs [reitit.frontend.history :as rfh])
            #?(:cljs [cognitect.transit :as transit])
            #?(:cljs [flatland.ordered.map :as fop])
            #?(:cljs [lambdaisland.fetch :as fetch])
            #?(:cljs [lambdaisland.uri :as uri])
            #?(:cljs [dk.cst.theophrastus.term :as term])))

(def default-state
  "The user's state before any page is shown. The preferences (languages,
  full-screen, the editor, edit mode, detail level) come from the page:
  the client takes them from the first page, the server from each request.
  The :changes are
  the pending changes of an editor (see dk.cst.dannet.change), the :nodes
  are the places of the blank nodes that they change, and the :labels are
  those of the resources in the changes, for a page that doesn't have them.
  The :check is what the server last said about the changes, and the
  :references are how many triples point to what the changes unreference.
  The :saved are the changes as they were when they were last saved as a
  file, and :saved-as is the name of that file. The file is :on-github? when
  it was opened on GitHub as a new file and not saved by the browser. The
  browser's storage holds a copy of the changes. The session is
  :kept? once the copy is taken up, and :not-stored? and :unusable say what
  went wrong with it (see ui.edit.session)."
  {:languages    nil
   :search       {:completion {}
                  :s          ""}
   :full-screen  false
   :show-editor  false
   :edit-mode    false
   :changes      []
   :nodes        {}
   :labels       {}
   :saved        nil
   :saved-as     nil
   :on-github?   nil
   :detail-level :normal
   :section      {:semantic {:display {:diagram-mode :radial}}}})

;; The user's current browsing session.
(defonce session
  (atom default-state))

(defn display-path
  "The path in `session` of the view that section `id` displays, e.g. :table;
  reachable via `opts`, since the session is merged into them."
  [id]
  [:section id :display :selected])

(def diagram-mode-path
  ;; When the semantic section shows its diagram, `:diagram-mode` picks which
  ;; one (:radial, :sunburst, :sunburst-orthogonal or :sunburst-meronym); it is
  ;; reset to :radial on a full page load.
  [:section :semantic :display :diagram-mode])

(def windows?
  #?(:cljs (and (exists? js/navigator.appVersion)
                (str/includes? js/navigator.appVersion "Windows"))))

(defn normalize-url
  "Normalize a `path` to work in both production and development contexts.

  When accessing using Windows in dev, the OS is assumed to be virtualised and
  localhost:3456 of the macOS host to be available at mac:3456 instead."
  [path]
  (if shared/development?
    (if windows?
      (str "http://mac:3456" path)
      (str "http://localhost:3456" path))
    path))

(defn- scroll-state
  "A history state that records the scroll position of the page content."
  []
  #?(:cljs (when-let [content (js/document.getElementById "content")]
             #js {:scroll (.-scrollTop content)})))

(defn save-scroll!
  "Store the scroll position of the page content in the current history entry,
  so that going back or forward to the entry can restore it."
  []
  #?(:cljs (.replaceState js/window.history (scroll-state) "")))

(defn navigate-to
  "Navigate to internal `url` using reitit.

  With `replace?`, the new page replaces the current one in the history. With
  `keep-scroll?`, it keeps the current scroll position instead of starting at
  the top."
  [url & [{:keys [replace? keep-scroll?]}]]
  #?(:cljs (if (not-empty url)
             ;; Not rfe/push-state, which always sets a nil history state: with
             ;; keep-scroll?, the new entry carries the current scroll position.
             (let [history @rfe/history
                   href    (rfh/-href history url)
                   state   (when keep-scroll? (scroll-state))]
               (save-scroll!)
               (if replace?
                 (.replaceState js/window.history state "" href)
                 (.pushState js/window.history state "" href))
               (rfh/-on-navigate history url))
             (t/log! {:level :warn
                      :data  {:url      url
                              :from     js/window.location.href
                              :referrer js/document.referrer
                              :stack    (.-stack (js/Error.))}}
                     "navigate-to called with empty URL"))))

#?(:cljs
   (do
     (def transit-read-handlers
       {"rdf/langstring" term/read-langstring
        "rdf/literal"    term/read-literal
        "omap"           #(into (fop/ordered-map) %)
        "f"              parse-double})                     ; BigDecimal

     (def transit-reader
       (transit/reader :json {:handlers transit-read-handlers}))

     ;; The in-flight fetches by URL, each with its AbortController. While there
     ;; are any, <html> has a data-fetching attribute, which the CSS shows as a
     ;; loading indicator.
     (defonce fetches
       (atom {}))

     (add-watch fetches ::loading-indicator
                (fn [_ _ _ m]
                  (if (empty? m)
                    (.removeAttribute js/document.documentElement "data-fetching")
                    (.setAttribute js/document.documentElement "data-fetching" ""))))

     (defn clear-current-fetch
       "Clear `url` from the ongoing fetch table (done after fetches complete)."
       [url]
       (swap! fetches dissoc url))

     (defn abort-current-fetch
       "Abort an ongoing fetch for `url`."
       [url]
       (when-let [controller (get @fetches url)]
         (.abort controller)
         (clear-current-fetch url)))

     (defn abort-stale-fetches
       "Abort all in-flight fetches. Called on navigation to prevent stale data
       from previous pages being processed after the user has moved on."
       []
       (doseq [[url controller] @fetches]
         (.abort controller))
       (reset! fetches {}))

     ;; The `:transit` query parameter is there to circumvent the browser
     ;; caching the transit data instead of an HTML page, which can result in a
     ;; weird situation where clicking the back button and then forward
     ;; sometimes results in transit data being displayed rather than an HTML
     ;; page. Responses are cached for a day, so its value is bumped whenever
     ;; the Transit format changes; cached responses in the old format are then
     ;; never used. The app also sends the name of its JS file as :js; when
     ;; either differs from the server's, the server has the app load the page
     ;; again (see resources/outdated-app?).
     (def transit-param
       (let [js js/document.documentElement.dataset.js]
         (cond-> {:transit shared/transit-version}
           js (assoc :js js))))

     ;; Currently lambdaisland/fetch silently loses query strings, so they are
     ;; parsed back out of the URL below to keep them intact.
     (defn fetch!
       "Request the resource at `url` with the lambdaisland.fetch `opts`,
       returning a promise of the response map.

       The promise resolves to nil when a newer fetch of `url` or a navigation
       aborts it. Callers clear the fetch with `clear-current-fetch` once done."
       [url & [{:keys [query-params method] :or {method :get} :as opts}]]

       (abort-current-fetch url)

       (let [string-params (uri/query-string->map (:query (uri/uri url)))
             query-params' (merge string-params query-params transit-param)
             controller    (new js/AbortController)
             signal        (.-signal controller)
             opts*         (merge {:method              method
                                   :transit-json-reader transit-reader
                                   :signal              signal}
                                  (assoc opts
                                    :query-params query-params'))]
         (swap! fetches assoc url controller)
         (-> (fetch/request (normalize-url url) opts*)
             ;; Aborted fetches throw an AbortError. This is expected behaviour
             ;; when looking up search suggestions, so we don't need to litter
             ;; our console with these false positives.
             (.catch #(when-not (= "AbortError" (.-name %))
                        (throw %))))))

     ;; The requests that store a cookie, by its key. They aren't in `fetches`,
     ;; which a navigation aborts: the session would then show a cookie that
     ;; the browser never got.
     (defonce cookie-requests
       (atom {}))

     (defn update-cookie!
       "Apply `f` to cookie at key `k`, storing the result in the session.
       Returns a promise of the server's response, which sets the cookie in
       the browser, or of nil when a later update of the cookie took its
       place.

       If the request fails, the session gets its old value back and the
       promise is rejected."
       [k f]
       (let [old        (get @session k)
             v          (get (swap! session update k f) k)
             controller (new js/AbortController)]
         (some-> (get @cookie-requests k) (.abort))
         (swap! cookie-requests assoc k controller)
         (-> (fetch/request "/cookies"
                            {:method              :put
                             :body                {k v}
                             :transit-json-reader transit-reader
                             :signal              (.-signal controller)})
             (.then (fn [{:keys [status] :as response}]
                      (when-not (<= 200 status 299)
                        (throw (ex-info "The cookie wasn't stored"
                                        {:status status})))
                      response))
             (.catch (fn [e]
                       (when-not (= "AbortError" (.-name e))
                         ;; unless a later update has changed it since
                         (swap! session
                                #(cond-> % (= v (get % k)) (assoc k old)))
                         (throw e)))))))

     (defn reload-page!
       "Fetch the page at the current address again and show it in place of
       the page on screen, at the same scroll position and with the focus
       on the same element."
       []
       (let [focused js/document.activeElement
             refocus #(js/requestAnimationFrame
                        (fn []
                          (when (= js/document.body js/document.activeElement)
                            (.focus focused #js {:preventScroll true}))))]
         (navigate-to (str js/location.pathname
                           js/location.search
                           js/location.hash)
                      {:replace? true :keep-scroll? true})
         ;; Showing a page takes the focus away (see the router). A page
         ;; that is fetched is shown when its fetch is cleared.
         (if (empty? @fetches)
           (refocus)
           (add-watch fetches ::refocus
                      (fn [_ _ _ m]
                        (when (empty? m)
                          (remove-watch fetches ::refocus)
                          (refocus)))))))))

(defn toggle-full-screen!
  "Toggle the `:full-screen` cookie and scroll the content pane to the top, so
  that entering or leaving full screen reads like a page change."
  []
  #?(:cljs (do
             (update-cookie! :full-screen not)
             (some-> (js/document.getElementById "content")
                     (.scroll #js {:top 0})))))
