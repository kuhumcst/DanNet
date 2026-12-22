# The editor

Edit mode lets you change the values of an entry on its own page. It is a
preview: the browser keeps each edit as a pending change, and nothing writes
to the database. This page explains how the parts fit together, and the
docstrings say what each function does.

## Edit mode

The pencil button in the header of an entry page turns edit mode on and off
by setting the `edit-mode` cookie. The button, the cookie and the routes
under `/dannet/edit/` (see [web.edit](/src/main/dk/cst/dannet/web/edit.clj))
only work when the editor is turned on, i.e. when the `DANNET_CHANGES`
environment variable names the changes repository or its `merged.edn` file
(see [Running the Editor](/README.md#running-the-editor)). This
is checked by `editor?` in
[web.instance](/src/main/dk/cst/dannet/web/instance.clj). The one exception
is the route that checks a change file, which is always available (see
"Checking and saving").

A site with the editor still hides it from a visitor. The pencil button only
shows in a browser where the checkbox on the privacy page is ticked, which
sets the `show-editor` cookie. Next to the checkbox, the page says what the
browser stores once the editor is on. Without that cookie the `edit-mode`
cookie does nothing (see `shows-editor?` in
[web.response](/src/main/dk/cst/dannet/web/response.clj)). The routes under
`/dannet/edit/` answer either way, since they only read.

In edit mode, an entry page shows each of its sections as a table. A row
with a value that you can edit shows its values as fields. Every other row is
faded, with a padlock that says why it's locked.

The code that only the editor uses is kept apart from the site's. Its
components are in `web/ui/edit/`, its routes are in `web/edit.clj` and
`web/edit/`, and its styles are in `edit.css`. The components of the site
only call into it where a page differs in edit mode, e.g. the table calls
`ui.edit` for a row and the header of an entry calls `ui.edit.header`.

## Changes

A change is a map of the triples to `:retract` and the triples to `:add`.
[Change files](/doc/change-files.md) describes the whole format, which the
release build uses for its corrections too.

The pending changes are a vector with one change for each edit, so you can
undo each edit on its own:

```clojure
[{:add #{[:dn/synset-3047 :wn/hypernym :dn/synset-3049]}}
 {:retract #{[:dn/synset-3047 :wn/lexfile "noun.animal"]}
  :add     #{[:dn/synset-3047 :wn/lexfile "noun.Tops"]}}]
```

They are the `:changes` of the session, which is an atom in
[web.app](/src/main/dk/cst/dannet/web/app.cljc). The docstring of
`default-state` describes the other keys that go with the changes.

The browser's storage holds a copy of the changes, so they are still there
when you reload the page or open another tab (see `keep-work!` in
[edit.session](/src/main/dk/cst/dannet/web/ui/edit/session.cljc)). The copy
is taken up after the first page is drawn, since the server renders that
page without the changes. Until then a page in edit mode hides its content,
so that the values of the data don't show first.

Three things keep the copy from going wrong unseen:

- The copy names the version of its form. A copy that can't be read, that
  another version of the editor wrote, or that holds anything but pending
  changes (see `usable?`) is moved aside and not overwritten. The page of
  the changes says so, with a link that downloads the copy and a button
  that deletes it.
- A tab reads the copy again when it is shown, since it can miss what
  another tab wrote while it was put away.
- When the browser refuses to store the changes, the page of the changes
  says that they will be gone when the page is closed.

The copy doesn't know whether the data has changed under the changes. The
check finds that out.

The session also keeps the changes as they were when you last saved them as
a file, or loaded a file into an editor without changes. While the pending
changes differ from those, the header of an entry page has an exclamation
mark before the number of changes, with the tooltip "Ikke gemt som fil". The
changes page says the same in words after the number (see `saved?` in
edit.session). An edit that you undo again leaves them saved. The browser
can't tell whether you kept the file.

The session keeps the name of that file too. Once a file of that name is
merged, its changes are part of the data, and the changes page offers to
remove them from the list (see "Checking and saving").

## From a click to a redrawn row

1. You click a field, type a text in its input and press Enter.
2. The input parses the text with the input type of the row (see
   [ui.edit.input-type](/src/main/dk/cst/dannet/web/ui/edit/input_type.cljc)),
   e.g. as a text in a language, or as a resource that has to exist.
3. The field passes a function such as `change/replace` to `value/edit!`,
   which applies it to the pending changes.
4. The session has changed, so Rum draws the page again from `render-opts`
   in [ui.model](/src/main/dk/cst/dannet/web/ui/model.cljc), which merges
   the page data with the session.
5. For each row, `cell` in
   [ui.edit.row](/src/main/dk/cst/dannet/web/ui/edit/row.cljc) works out the
   fields from the values in the page data and the pending changes. A
   changed value has a status such as `:added` or `:retracted`, which its
   field shows as a tint.

The page data itself never changes: a page shows the data as the pending
changes would leave it.

The docstring of [ui.edit](/src/main/dk/cst/dannet/web/ui/edit.cljc) has the
rules that every field follows, e.g. what each tint means, and says where
each kind of field is.

## What decides the fields

The rules, the shapes and the origins decide which values have fields and
what a field accepts.

### The rules

The rules are a map in
[editable](/src/main/dk/cst/dannet/editable.cljc). They say which resources
you can edit (only those in `dn:` for now), which properties never have
fields and what a new entry is made of. The components read them as the
`:edit-rules` of a page. To make more of the data editable, change the
rules.

### The shapes

The editorial shapes say what a valid entry looks like. The fields and the
check of your changes read the same shapes, so you only write a rule once.
E.g. this shape in
[editorial.ttl](/resources/schemas/internal/shapes/editorial.ttl) is about
the part of speech of a word:

```turtle
dns:EditorialWordShape-partOfSpeech a sh:PropertyShape ;
    sh:path wn:partOfSpeech ;
    sh:maxCount 1 ;
    sh:in ( wn:noun wn:verb wn:adjective ) ;
    sh:severity sh:Violation ;
    sh:message "wn:partOfSpeech skal være wn:noun, wn:verb eller wn:adjective."@da ,
               "wn:partOfSpeech must be one of wn:noun, wn:verb, or wn:adjective."@en .
```

In [db.shapes](/src/main/dk/cst/dannet/db/shapes.clj),
`property-constraints` turns it and the base shape of a word into a
constraint:

```clojure
(get-in @shapes/editorial-constraints [:ontolex/Word :wn/partOfSpeech])
; => {:must {:min 1 :max 1 :in [:wn/noun :wn/verb :wn/adjective]}}
```

When the editor is turned on, the server adds the constraints of an entry's
classes to its page data as `:constraints`. The row of the part of speech
then has a dropdown of the three values, takes no second value and marks its
value as one that you can't remove.

A constraint is under `:must` when its shape blocks a write, and under
`:should` when it only warns. Only a shape of a single property becomes a
constraint. A rule about several values, e.g. one written as a SPARQL query,
only runs when you check the changes.

### The origins

Theophrastus returns each value of an entity with its origins, which say
where the value comes from, e.g. the `dn:` graph or inference. The page data
has them as `:origins`. You can only edit a value that the `dn:` graph
holds, since that's where changes go. For any other value, `lock` in
[ui.edit.lock](/src/main/dk/cst/dannet/web/ui/edit/lock.cljc) returns the
reason that the padlock shows, e.g. that the value is inferred.

## New entries

A template in the `:entries` of the rules is a change with gaps (see
[entry](/src/main/dk/cst/dannet/entry.cljc)). E.g. the template of a sense
has a gap for its word and a gap for its synset. In a row with a template,
the add button opens a dialog where you find or make the entry that fills
the gap. A new entry has a temporary ID such as `dn:new-sense-1`, and gets
a permanent one when its change file is accepted (see "Checking and
saving").

The server has no page for a new entry. The browser makes the page from the
pending changes, and only fetches the constraints of the entry's class from
`/dannet/edit/entry`. When you load the address of a new entry directly,
e.g. on a reload, the server sends an empty page, and the browser makes the
page once it has taken up the pending changes. Without a change that makes
the entry, it goes to the changes page.

## Removals

You remove an entry of the data as a whole, since removing only a link would
leave a broken entry, e.g. a sense without a synset. A wizard fetches what
goes with the entry from `/dannet/edit/removal` (see `removal-parts` in
[db.change](/src/main/dk/cst/dannet/db/change.clj)), e.g. the senses of a
word. It asks you about what the removal would leave empty, e.g. the synset
of a last sense.

The removal is one change. It retracts the triples of the entry and names
the entry under `:unreference`, which also retracts whatever points to the
entry when the change is applied.

The code uses one verb for each case: a change retracts a triple, you remove
an entry of the data, and you discard a new entry.

## Checking and saving

The changes page lists the pending changes by resource (see
[ui.edit.changes](/src/main/dk/cst/dannet/web/ui/edit/changes.cljc)). The
controls that act on all of them are in one grid above the list, and one
line below the grid says what the last of them did. What went wrong is shown
as an error or a warning, with what the server said folded inside it. The check button posts
the changes to `/dannet/edit/check` as the text of a change file. The
server then calls `validate-changes` in db.shapes. It makes the changes in
a copy of the `dn:` graph in memory, adds the values that the release build
would derive and validates every resource that the changes touch. It leaves
out the problems that a resource already had, so you only see what your
changes break.

The check always starts from the release in the database. A site with the
editor has two views of its data (see `release-view` and `editor-view` in
[web.instance](/src/main/dk/cst/dannet/web/instance.clj)): the release, and
the release with the merged changes applied on top. The changes are applied
in memory (see `with-merged`), so the database itself isn't modified.

Edit mode picks the view of a request (see `view-ic` in web.resources).
With edit mode off, pages, searches and SPARQL queries answer as the release
does. With edit mode on, they include the merged changes, so the pencil
button loads the page again when it is pressed. The editor's own routes
always read the view with the merged changes. The exports and the statistics
describe a release, so they refuse a db map with merged changes (see
`assert-no-merged-changes` in release). The site's own `db` is the release.

The site checks the merged file when it starts and once a minute after that,
and makes the view with the merged changes again when the file has changed
(see `take-in-merged!`). If that fails, e.g. because the file is for another
release, the site is left unchanged, a warning is logged once, and the next
check tries again. A site that can't use its merged file when it starts
shows the release in edit mode too, and the changes page says why.

A request uses the same view from start to finish. If the site replaces the
view in the meantime, the request still adds its page to the cache. That
entry would keep the old view in memory, so at each check the site also
drops the cache entries of views that it no longer shows (see
`forget-replaced!`).

Browsers can cache pages and SPARQL results for a day. In edit mode these
are sent with `no-cache` instead (see `cache-control` in
[web.response](/src/main/dk/cst/dannet/web/response.clj)), so the browser
revalidates its copy on every use and newly merged changes show up at once.
The editor's own lookups, e.g. of the words that start with a text, read the
merged changes in both modes. They are sent with `no-store`, so a browser
never keeps them.

A response that the browser can cache has an `ETag`, which the browser sends
back when it revalidates. If the response hasn't changed, the server returns
an empty 304 (see `->cache-ic` in
[web.resources](/src/main/dk/cst/dannet/web/resources.clj)). In production
the `ETag` is a hash of the request and of a counter that is incremented on
every reload (`etag` in web.resources, `generation` in web.instance), so the
304 is returned without generating the response. In development the `ETag`
is a hash of the body.

The body of the request can also be a map of the `:changes` and a `:base`.
The server makes the changes of the base first and doesn't validate them.
They are changes that are accepted already, so the check runs on the data as
it will be. The check job of the changes repository sends every other merged
file as the base. The editor sends none, and the server then uses the merged
changes that its pages show. An empty base is still a base, so such a check
runs on the release alone. A site that has just started hasn't read its
merged file yet, and refuses a check without a base as busy until it has.

Anyone can call the check in production, so the work on a change file has
limits (see `limited` in web.edit). The load route has the first three of
them.

- **Size:** the changes can hold 1 MB and the base 8 MB, each measured as
  the text of a change file (see `too-large?`). More is answered with 413.
  The limits are separate so that a file that passes in the editor isn't
  refused as too large on its pull request, where the base is sent along.
- **One at a time:** the work runs on one thread, and four calls can wait
  for it. A check validates on a whole processor and keeps its changes in
  memory, and the production host has two processors.
- **Time:** the wait and the work can take 120 seconds together. After that
  the answer is 503, with a `Retry-After` field, and so it is when too many
  calls are waiting. The check looks at the time before each resource that
  it validates, so it also stops then and frees the thread.
- **Rate:** in production, a client gets ten checks a minute, and then 429.
  This is one more policy of the site's rate limit (see web.service).

A body can be anything, so the work never throws. A text that isn't a
change file is answered with an `:error`, and so is a change of the wrong
form, with the names of its problems. Whatever else fails is logged and
answered with 500.

The SPARQL endpoint has the same kinds of limits. The two share what the
libraries have: the pools, the time limit and the limit on the size of a
body from Theophrastus, and the rate limit. A query that runs out of time
can't be stopped, so its pools have no queue, and that is the main
difference.

Blank nodes need a step of their own, since their labels don't last from one
release to the next. A pending change names a blank node by its label on the
page, and the session keeps the place of the node under `:nodes`. When you
check or save the changes, `submission` in change swaps each label for a
pattern that finds the node:

```clojure
[{:where   [[:dn/word-11021628 :ontolex/canonicalForm ?node]]
  :retract #{[?node :ontolex/writtenRep #rdf/langstring ["hund" "da"]]}
  :add     #{[?node :ontolex/writtenRep #rdf/langstring ["hunde" "da"]]}}]
```

The link "Gem som fil" saves this text as a change file, named after the
time that it is saved at.

The link "Opret pull request" opens GitHub's page for a new file in the
changes repository, with the same name and text filled in. Committing the
file there makes the pull request. The site has the link when
`DANNET_CHANGES` is the address of the repository on GitHub. The text is in
the link itself, so the editor only shows the link while it is under 4,000
characters. Larger changes are saved as a file and uploaded on GitHub.

A saved file becomes a change of the next release when its pull request is
merged in the changes repository. The merge job there calls `accept-files!`
in [change.repository](/src/main/dk/cst/dannet/change/repository.clj), which
gives each new entry a permanent ID, e.g. `dn:synset-e12` in place of
`dn:new-synset-1`. A temporary ID only means something inside its own file,
so two files can both have `dn:new-synset-1`. The next number of each kind
follows the highest one in the accepted files, of this release and of the
earlier ones, so no count is kept anywhere.

The merge job also writes `merged.edn`, which has every accepted change in
one file (see [The merged file](/doc/change-files.md#the-merged-file)). Two
things read it. A site with the editor applies its changes in memory, and
the build of a release applies them to the database. A database that is
built between releases holds the last release, without the merged changes.

The changes page says what the editor works from as three facts above its
controls, in a grid with the same columns: the release, the number of
changes merged since, and the number of pending changes (see `facts` in
ui.edit.changes). The merged files are at the end of the page, in a list
that opens (see `merged-file-list`). A warning below the controls says when
the site couldn't load its merged file.

Once your own file is merged and the site has loaded it, its changes are in
the data and still in the list of pending changes. A new entry of the file
then shows twice, and saving the list again would create it twice. So the
changes page warns below its controls when a file with the name of your
saved file is merged (see `merged-file` in edit.session), with a button that
removes all changes from the list. A file that was renamed before it was
merged has another name, so the list of merged files has the same button.

A merged change can create a blank node, e.g. a new form of a word. The site
labels such a node after its change file and the position of the change in
that file (see `places` in change.repository), so the node keeps its label
each time the site applies the changes. A pending change to the node then
still finds it after a restart.

The build of a release stops at a change with a temporary ID, which must
never be released. It also stops at a change that makes an entry whose ID
the data already has, and the check refuses such a change too.

## Loading a change file

The last control of the grid takes a change file, e.g. one that you saved
earlier, and adds its changes after the pending ones. It is the only control
when there are no changes.

A file finds a blank node by a pattern, and the editor names it by its label
on the page. The server can turn the one into the other, so the browser
posts the text of the file to `/dannet/edit/load`. There, `pending` in
[db.change](/src/main/dk/cst/dannet/db/change.clj) makes the changes in
order in a copy of the `dn:` graph in memory. It returns them as the editor
keeps them, with each ?variable as the node that it finds and with the place
of that node. This is the reverse of `submission`, so a file that is loaded
and saved again has the same text.

In the browser, `with-file` in change adds the answer to the session:

- A temporary ID that the pending changes have too gets another number, e.g.
  `dn:new-synset-2`, since the IDs of a file only mean something inside it.
  A new blank node gets another label in the same way.
- A change that is pending already is left out, so loading a file twice
  doesn't repeat its edits. A new entry has no name to know it by, so it
  comes in a second time.
- A file with a change that can't be made to the data isn't loaded at all.
  The page shows the change and what the server said about it.
- A file that is larger than 1 MB isn't sent.
- A file with changes that the editor can't show or keep isn't loaded
  either (see `storable?` in edit.session). The editor shows a resource by
  its prefix, so it can't show an IRI in angle brackets as a subject or a
  property. It can't keep a value that the browser's storage doesn't give
  back as it was, e.g. a number that JavaScript can't hold.

Each section of the list is drawn on its own. When one fails, a message and
a button that takes its changes away stand in for it (see `unshown`), and
the rest of the page works as before.

The file is read against the data, not against the pending changes. When it
changes a value that a pending change also changes, both changes are kept,
and the check says that one of them can't be made.

## Why it is built this way

- **The server applies the merged changes, not the browser.** The browser
  only has the page on the screen, so searches, lookups and removals would
  still answer from the release.
- **The database only holds the release.** A rebuild at every merge would
  give every blank node a new label and break the pending changes to them.
- **The check starts from the release and gets its base in the request.**
  The check job sends every merged change as the base, so on the merged
  view they would be applied twice.
- **Edit mode is the only switch between the two views.** A second switch
  would add two combinations that have no use.
- **The site reads the merged file once a minute.** A webhook needs a secret
  and a route that GitHub can reach, which a site on your own computer
  doesn't have.
- **A blank node from a merged change is labelled after its change file.**
  Its position in `merged.edn` shifts when another file is merged.
- **The merge job hands out the permanent IDs.** An ID made in the browser
  would need a random part to be unique.

The costs:

- You need a GitHub account.
- Proposals and their authors are public for good.
- Unfinished work is in one browser.
- Readers wait for a release to see a merged change.

## Tests

The data of the editor and its components are in separate namespaces, so
most of the code has tests that run on the JVM. One of them,
[random_test](/test/dk/cst/dannet/web/ui/edit/random_test.clj), makes random
mixes of edits and checks what has to hold after each one. No test runs in a
browser, so you have to try the clicks, the focus and the dialogs by hand.

The folder `test/change-files/` has files that aren't change files, files
with a change of the wrong form and files with odd values, each named after
what it is. The tests of whatever takes a file from outside go through them
(see [bad_files](/test/dk/cst/dannet/bad_files.clj)): the reader, the check,
the load, the limits of the routes, the browser's storage, the list of the
changes and the jobs of the repository. You can also load them in the editor
by hand, and `real-data/` has two more for that. Add a file there when a new
kind of bad file turns up.
