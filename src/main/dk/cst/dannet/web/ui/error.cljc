(ns dk.cst.dannet.web.ui.error
  "The message and the mark that an error or a warning is shown with, and
  the error boundary mixin and macros that catch render errors.

  Each tool has its own place:
    - 'try-render' puts an error boundary (CLJS) and a try/catch around a
      component subtree: the page, an entity section or a diagram.
    - 'try-render-with' puts a plain try/catch around a function that builds
      hiccup, e.g. 'rdf/transform-val'.
    - 'try-static-render' (CLJS only) catches errors in imperative DOM code,
      e.g. ref callbacks.

  All caught errors are logged via Telemere."
  (:require [rum.core :as rum]
            [taoensso.telemere :as t]
            #?(:clj [clojure.stacktrace])
            #?(:cljs [daiquiri.interpreter :as interpreter])
            #?(:cljs ["react-dom/server" :as react-dom-server])))

(def error-boundary-mixin
  "Rum mixin that catches render errors in the wrapped child component.

  Stores the error under ::error and the child that threw under ::errored-child,
  then logs via Telemere; CLJS only (no-op on CLJ)."
  #?(:cljs {:did-catch (fn [state error info]
                         (t/log! {:level :error
                                  :error error
                                  :data  {:info info}}
                                 "React render error")
                         (assoc state
                                ::error error

                                ;; React errors don't auto-reset once tripped.
                                ;; Recording which child threw lets
                                ;; 'error-boundary' keep the fallback while that
                                ;; same element re-renders, but recover when a
                                ;; different child arrives, i.e. on navigation.
                                ;; Otherwise, the error page sticks until a hard
                                ;; refresh has been by the user (not ideal).
                                ::errored-child (first (:rum/args state))))}
     :clj  {}))

(defn message
  "A message with the `severity` :error or :warning and a `text` in the
  reader's language. With `details`, e.g. a stack trace, it is a box that
  opens to show them.

  The site and the editor use it wherever something fails or breaks a rule,
  e.g. for a part of a page that fails to render, a failed query and a
  result of the check."
  [severity text & [details]]
  (let [attrs {:class (when (= severity :warning) "message--warning")}]
    (if details
      [:details.message attrs
       [:summary "⚠️ " text]
       [:pre.message__details details]]
      [:p.message attrs "⚠️ " text])))

(defn marked
  "The `text` with a wavy line under it, as a misspelt word has, and the
  `reason` why it is marked. A screen reader says the reason after the text,
  and the page shows it while the pointer or the focus is on the text, as it
  does for a marker (see rdf/marker).

  It marks a single text that something is wrong with, e.g. a value that
  fails to render or a typed text that isn't a value."
  [text reason]
  [:span.marked {:data-reason reason
                 :tab-index   0
                 :on-key-down #(when (= "Escape" (.-key %))
                                 (.blur (.-currentTarget %)))}
   text
   [:span.visually-hidden ": " reason]])

(defn- error-message
  "The message of the error `e`, with its stack trace as the details."
  [e]
  (message :error
           (ex-message e)
           #?(:cljs (.-stack e)
              :clj  (with-out-str
                      (clojure.stacktrace/print-cause-trace e)))))

(rum/defcs error-boundary < error-boundary-mixin
  "Wrap `child` in a React error boundary, showing `fallback` on error.

  On error the `fallback` shows, then clears automatically once `child` changes
  (e.g. on navigation); see 'error-boundary-mixin' for why. Default fallback is
  the message of the error. Prefer 'try-render'. Only active on CLJS."
  [state child fallback]
  (if (and (::error state)
           (identical? child (::errored-child state)))
    (or fallback (error-message (::error state)))
    child))

;; TODO: find a way to preserve backend errors in the frontend after SSR,
;;       e.g. log to console before React hydration replaces the content.
(defn fallback-content
  "Generate fallback hiccup for `e` using `fallback` or a default.
  
  Logs the error via Telemere. Default fallback is the message of the error,
  which opens to show its stack trace."
  [e fallback]
  (t/log! {:level :error
           :error e}
          "Render error caught")
  (or fallback (error-message e)))

#?(:cljs
   (defn static-markup
     "Render `hiccup` to a static HTML string in the browser.

     Unlike 'rum/render-static-markup', this works client-side: it interprets
     the hiccup into a React element and uses the bundled react-dom/server
     rather than a js/ReactDOMServer global (which shadow-cljs never defines)."
     [hiccup]
     (react-dom-server/renderToStaticMarkup (interpreter/interpret hiccup))))

(defn- emit-try-catch
  "Emit try/catch for `body` with `error-sym` and `catch-body`.
  
  When `cljs?` is true, catches :default; otherwise catches Exception."
  [cljs? body error-sym catch-body]
  (if cljs?
    `(try ~body (catch :default ~error-sym ~catch-body))
    `(try ~body (catch Exception ~error-sym ~catch-body))))

(defmacro try-render
  "Wrap `child` in try/catch, showing `fallback` on error.

  Wraps in 'error-boundary' for consistent SSR/hydration and to catch
  React rendering errors on CLJS.
  
  Examples:
    (try-render (component opts))
    (try-render (component opts) [:span \"error\"])"
  [child & [fallback]]
  (let [cljs? (:ns &env)]
    (emit-try-catch
      cljs?
      `(error-boundary ~child ~fallback)
      'e#
      `(fallback-content ~'e# ~fallback))))

(defmacro try-render-with
  "Wrap `child` in try/catch with `bindings` for error context.

  First symbol in `bindings` is bound to the exception. Remaining symbols
  are logged as context data. Meant for functions that build hiccup; React
  renders components later, so their errors need 'try-render' instead.
  
  Example:
    (try-render-with [e v opts]
      (transform-val* v opts)
      (marked (str v) (ex-message e)))"
  [bindings child fallback]
  (let [cljs?       (:ns &env)
        [error-sym & context-syms] bindings
        context-map (zipmap (map keyword context-syms)
                            context-syms)]
    (emit-try-catch
      cljs?
      child
      error-sym
      `(do
         (t/log! {:level :error
                  :error ~error-sym
                  :data  ~context-map}
                 "Render error caught")
         ~fallback))))

(defmacro try-static-render
  "Wrap `body` in try/catch, rendering fallback into `elem` on error.
  
  This is used for imperative DOM code (e.g. ref callbacks) that runs *outside*
  React's normal render cycle. It uses 'static-markup' to render the fallback
  hiccup directly into the element if needed.
  
  Examples:
    (try-static-render node (build-viz! node))
    (try-static-render app (rum/mount component app) fallback-page)"
  [elem & body]
  (let [cljs?    (:ns &env)
        fallback (when (> (count body) 1) (last body))
        body     (if fallback (butlast body) body)]
    ;; CLJS: wrap in try/catch. CLJ: no-op, just execute body.
    (if cljs?
      `(try
         ~@body
         (catch :default e#
           (set! (.-innerHTML ~elem)
                 (static-markup (fallback-content e# ~fallback)))))
      `(do ~@body))))
