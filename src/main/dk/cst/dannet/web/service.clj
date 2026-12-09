(ns dk.cst.dannet.web.service
  "Web service handling entity look-ups and schema downloads."
  (:require [clojure.core.async :as async]
            [clojure.string :as str]
            [io.pedestal.http :as http]
            [io.pedestal.http.cors :as cors]
            [io.pedestal.http.route :as route]
            [io.pedestal.http.ring-middlewares :as middleware]
            [io.pedestal.interceptor]
            [taoensso.telemere :as t]
            [taoensso.telemere.utils :as tu]
            [dk.simongray.ratelimit.pedestal :as ratelimit.pedestal]
            [dk.cst.dannet.web.edit :as edit]
            [dk.cst.dannet.web.instance :as instance]
            [dk.cst.dannet.web.resources :as res]
            [dk.cst.dannet.web.response :as resp]
            [dk.cst.dannet.prefix :as prefix]
            [dk.cst.dannet.shared :as shared])
  (:import [org.apache.jena.sparql.expr NodeValue])
  (:gen-class))

(defonce server (atom nil))
(defonce conf (atom {}))                                    ;TODO: use?

(defn routes
  []
  (route/expand-routes
    (cond->
      #{;; Frontend redirects
        res/root-route
        res/dannet-route

        ;; See also: middleware/cookies added below as a default interceptor!
        res/cookies-route

        ;; API and other single content-type routes
        res/export-route
        res/schema-download-route
        res/sparql-route
        res/metadata-route
        res/relations-route

        ;; Non-entity routes which support content-negotiation
        res/markdown-route
        res/search-route
        res/autocomplete-route

        ;; Various entity routes which support content-negotiation
        (res/prefix->entity-route 'dn)
        (res/prefix->entity-route 'dnc)
        (res/prefix->entity-route 'dns)
        (res/prefix->entity-route 'dnt)
        (res/prefix->entity-route 'dnp)
        (res/prefix->entity-route 'frame)
        res/external-entity-route
        res/unknown-external-entity-route

        ;; These special routes ensure that we also match the individual
        ;; dataset or schema resources; can't use the 'prefix->entity-route'
        ;; for this.
        (res/prefix->dataset-entity-route 'dn)
        (res/prefix->dataset-entity-route 'dns)
        (res/prefix->dataset-entity-route 'dnc)

        ;; A change file is checked before it is accepted, also by others.
        edit/check-route}

      (instance/editor?) (into edit/routes))))

(defn remove-trailing-slash
  [s]
  (if (and (str/ends-with? s "/") (not= s "/"))
    (subs s 0 (dec (count s)))
    s))

(def trailing-slash
  (io.pedestal.interceptor/interceptor
    {:name  ::trailing-slash
     :enter (fn [ctx]
              (-> ctx
                  (update-in [:request :uri] remove-trailing-slash)
                  (update-in [:request :path-info] remove-trailing-slash)))}))

;; The stylesheets refer to the images by a fixed URL, so a browser that
;; guesses how long to keep an image would go on showing an old icon.
(def cache-images
  "Says how long the browser can reuse an image: for a day, as with the
  pages, or in development only after checking that it hasn't changed."
  (let [cache-control (if shared/development? "no-cache" resp/one-day-cache)]
    (io.pedestal.interceptor/interceptor
      {:name  ::cache-images
       :leave (fn [{:keys [request response] :as ctx}]
                (if (and response
                         (str/starts-with? (:uri request) "/images/")
                         (not (get-in response [:headers "Cache-Control"])))
                  (assoc-in ctx [:response :headers "Cache-Control"]
                            cache-control)
                  ctx))})))

(defn req->composite-key
  "Generate composite key from `req` using IP, User-Agent, and Accept-Language,
  with the IP from resp/client-address."
  [req]
  [(resp/client-address req)
   (get-in req [:headers "user-agent"])
   (get-in req [:headers "accept-language"])])

(defn log-rate-limit!
  "Log that the `decision` refused a request."
  [_ decision]
  (let [{:keys [key quota]} (first (remove :allowed? (:results decision)))]
    (t/log! {:level :warn
             :data  {:key key :quota quota}}
            "Rate limit exceeded")))

;; 400 requests/minute based on fingerprinting; only the costly routes count, so
;; page assets and autocomplete keystrokes don't eat the quota. A check of a
;; change file costs far more than a page, so it has a quota of its own.
(def dannet-rate-limit-ic
  (let [costly-paths [(prefix/uri->path prefix/dn-uri)
                      prefix/external-path
                      prefix/sparql-path]]
    (io.pedestal.interceptor/interceptor
      (ratelimit.pedestal/rate-limit
        [{:name   "pages"
          :quota  400
          :window :minute
          :key    req->composite-key
          :when   (fn [{:keys [uri]}]
                    (some #(str/starts-with? uri %) costly-paths))}
         {:name   "check"
          :quota  10
          :window :minute
          :key    req->composite-key
          :when   (fn [{:keys [uri]}]
                    (= uri prefix/check-path))}]
        {:on-limit log-rate-limit!}))))

(defn ->service-map
  [conf]
  (let [csp (if shared/development?
              {:default-src "'self' 'unsafe-inline' 'unsafe-eval' localhost:* 0.0.0.0:* ws://localhost:* ws://0.0.0.0:* mac:* ws://mac:*"}
              {:default-src "'none'"
               :script-src  "'self' 'unsafe-inline'"        ; unsafe-eval possibly only needed for dev main.js
               :connect-src "'self'"
               :img-src     "'self'"
               :font-src    "'self'"
               :style-src   "'self' 'unsafe-inline'"
               :base-uri    "'self'"})]
    (-> {::http/routes            (if shared/development?
                                    #((deref #'routes))     ; rebuilt per request
                                    (routes))
         ::http/type              :jetty
         ::http/host              "0.0.0.0"
         ::http/port              3456
         ;; bounds concurrent requests (and thus peak heap) on the 2-core host
         ::http/container-options {:max-threads 32}
         ::http/resource-path     "/public"
         ::http/secure-headers    {:content-security-policy-settings csp}}

        ;; Extending default interceptors here.
        (http/default-interceptors)
        ;; TODO: consider route-differentiated rate limits instead
        (cond->
          (not shared/development?) (update ::http/interceptors #(cons %2 %1) dannet-rate-limit-ic))
        (update ::http/interceptors #(cons %2 %1) cache-images)
        ;; answers 304 when the browser's copy of a file is still current
        (update ::http/interceptors #(cons %2 %1) (middleware/not-modified))
        (update ::http/interceptors #(cons %2 %1) trailing-slash)
        (update ::http/interceptors #(cons %2 %1) res/error-ic)
        ;; cons turned the vector into a seq, so conj prepends here too, giving
        ;; CORS (dev), cookies, error-ic, trailing-slash, not-modified,
        ;; cache-images and rate limit (prod).
        (update ::http/interceptors conj middleware/cookies)

        ;; Make sure we can communicate with the Shadow CLJS app during dev.
        ;; The CORS interceptor handles preflight OPTIONS requests and adds CORS
        ;; headers. This is required for shadow-cljs dev server (port 7777) to
        ;; make cross-origin requests to this backend (port 3456).
        (cond->
          shared/development? (update ::http/interceptors
                                      #(cons (cors/allow-origin {:allowed-origins (constantly true)
                                                                 :creds           true}) %))))))

(def ^:private format-nsecs
  "Telemere's human-readable nanosecond formatter (e.g. 326724417 -> \"327ms\")."
  (tu/format-nsecs-fn))

(defn- concise-signal
  "One-line console rendering of a Telemere `signal`: timestamp, level, id,
  message, run-time (for traces), compact :data, and the error class on
  failures. Drops the default handler's parent/root/uid/host tree-tracking and
  the multi-line run block. The full structured signal is untouched, so a
  machine-readable handler could still be added alongside this one."
  [{:keys [inst level kind id msg_ data run-nsecs error]}]
  (str (subs (str inst) 11 19) " "                          ; HH:mm:ss (UTC)
       (format "%-5s" (str/upper-case (name level))) " "
       id
       ;; trace! auto-messages are just "(form) => val" noise; keep only the
       ;; real messages attached to log!/event! signals.
       (when-not (= kind :trace)
         (when-let [m (force msg_)] (str " - " m)))
       (when run-nsecs (str " (" (format-nsecs run-nsecs) ")"))
       (when (seq data) (str " " (pr-str data)))
       (when error (str " !" (.getSimpleName (class error)) ": " (ex-message error)))
       (System/lineSeparator)))

(defn- init-logging!
  "Configure DanNet's logging for app startup:
   - Quieten our own bootstrap/graph-build :debug chatter (scoped to our
     namespaces so other libraries' logging, e.g. Jena via SLF4J, is untouched).
   - Replace the default console handler with a concise one-line formatter."
  []
  (t/set-min-level! nil "dk.cst.dannet.*" :info)
  (t/add-handler! :default/console
                  (t/handler:console {:output-fn concise-signal})))

(defn init-db!
  "Initialise the database and its derived structures on a background thread,
  pre-warming the expanded-entity cache for the largest synsets."
  []
  (async/thread @instance/db @instance/synset-rels (instance/warm-up!)
                (instance/warm-entity-cache! 25)))

(defn start []
  (init-logging!)
  (let [service-map (->service-map @conf)]
    (init-db!)
    (instance/watch-merged!)
    (http/start (http/create-server service-map))))

(defn start-dev []
  (init-logging!)
  (set! NodeValue/VerboseWarnings false)                    ; annoying warnings
  (init-db!)
  (instance/watch-merged!)
  (reset! server (http/start (http/create-server (assoc (->service-map @conf)
                                                   ::http/join? false)))))

(defn stop-dev []
  (instance/unwatch-merged!)
  (http/stop @server))

(defn restart []
  (when @server
    (stop-dev))
  (start-dev))

(defn restart-refetch
  "Like restart, but first wipes the stale/version-bound bootstrap datasets and
  re-fetches the required versions, forcing a fresh db build. Use after a
  version-mismatch error to pull the expected release."
  []
  (instance/reset-db! true)
  (restart))

(defn -main
  [& args]
  ;; When uploading a db build from the dev machine the server, we want to skip
  ;; the bootstrap phase entirely.
  (when (not-empty (filter #{"--no-bootstrap"} args))
    (swap! instance/dannet-opts dissoc :input-dir))
  ;; Wipe stale/version-bound datasets and re-fetch the required versions before
  ;; building (mirrors restart-refetch).
  (when (not-empty (filter #{"--refetch"} args))
    (instance/reset-db! true))
  (start))

(comment
  @conf
  (restart)
  (restart-refetch)                                         ; wipe + re-fetch the expected datasets
  (stop-dev)
  #_.)
