# Merged changes: what a site shows and what the editor works from

This is a plan for the next step of phase 3 of the DanNet editor. It was
written on 8 December 2026 and extended the day after. Steps 1 and 2 were
built on 9 and 10 December 2026. Of step 3, the two views in one server were
built on 11 December 2026, and fetching the merged file from GitHub on 14
December 2026. A trial ran the jar on Java 21 that day too.

A change to DanNet is proposed as a change file, checked, and merged in the
changes repository (see [the direction of phase 3](/doc/editor-phase-3-direction.md)).
A merged change is accepted but not released. This document answers one
question: **where do merged changes live until the next release, and who
sees them?** It also lists the ways of building this that look right and
would have to be redone.

The plan was checked twice against the code by readers who hadn't written
it, and the risky parts were tried in the running development server. What
was tried is under "What the research found". Two parts were added on 9
December 2026 and only I have read them: an editing site that takes in
merges by itself, and one server for readers and editors.

## In short

- **The problem.** The check of a pull request fails for every pull request
  when it asks a site that was built from source. Such a site has the merged
  changes in its database, and the check makes them a second time.
- **The rule.** A database holds a release and nothing more. Merged changes
  are a layer on top of it that is made in memory and never written to it,
  except when a release is produced.
- **The finding.** A server can hold that layer itself at almost no cost. An
  editor then sees merged work on every page, in search and in lookups, and
  the browser doesn't apply merged changes at all. The direction listed this
  for later ("The snapshot on the server"). It should replace the browser
  part of piece 8, not follow it.
- **What people see.** Three layers: the release, the merged changes and
  your own pending changes. Edit mode off shows the first, and edit mode on
  shows all three.
- **The plan.** Four steps. The first, built on 9 December 2026, makes a
  database built from source hold the release, which repairs the check. The
  second gives an editing site the layer and keeps it current. The third
  puts both views in one server, before others are invited. The fourth can
  wait.

## The problem

Take the first change of the merged file about links to the Open English
WordNet:

```clojure
{:retract #{[:dn/synset-37515 :wn/eq_synonym :en/oewn-09381255-n]}}
```

1. The release of 2 October 2026 has that link.
2. The change file that removes it is merged.
3. A site is built from source: the release, with every merged change made.
   The link is gone from its data.
4. A pull request arrives. The check job sends the site every merged change
   as the base, and the file to check. The site makes the base first.
5. The first change of the base can't be made, since the link is gone
   already. The check fails before it looks at the file.

The check job assumes that a site has the release. A build from source
doesn't work that way: it makes the changes of the next release whenever
`to` and `from` in `release.clj` differ, and `to` has been `"SNAPSHOT"`
since 28 October 2026. Nothing showed this until 8 December 2026, when the
changes repository got its first merged files.

The public site is not affected. It starts with `--no-bootstrap`
(`docker/dannet/start.sh`), which opens the database that was built for the
release and never builds one. So wordnet.dk already holds the release.

## The rule

| | Starts from | Merged changes |
| --- | --- | --- |
| The public site | the release | not made |
| An editing site | the release | made in memory, and again after each merge |
| The check | the release | made in memory for each check |
| The build of a release | the release | written to the new database |

An **editing site** is a site whose pages show the release with the merged
changes. The site on your own computer is one. The public site isn't, until
step 3 gives it both: the release for readers and the layer for edit mode.

Two things follow:

- **A database is the same wherever it is built,** and what differs between
  sites is only whether the layer is on.
- **A database is no longer rebuilt at every merge.** The labels of its blank
  nodes then stay the same from one start to the next. The editor keeps
  pending changes to a blank node by that label, and today every merge
  breaks them.

"The release" needs one qualification. A database that is built from source
holds the files of the release, plus the English and FrameNet data that the
code fetches. It is not the same bytes as the database of the public site.
The differences that are known:

- **The FrameNet graph lacks `skos:inScheme`.** It is rebuilt from PreMOn,
  and only `add-in-scheme!` marks it, which runs when a release is produced.
- **The metadata and the statistics are written again** from the code as it
  is now.
- **The English data follows the versions in `release.clj`.** A new version
  of the Open English WordNet between releases changes every database that
  is built from source, and not the public one.

## What a reader and an editor see

The data has three layers:

- **The release:** what is published and can be downloaded.
- **The merged changes:** accepted in the changes repository and not yet
  released.
- **Your pending changes:** only in your browser.

Edit mode off shows the release. Edit mode on shows all three, and one line
in the editor says what they are, e.g. "the release of 2 October 2026, with
12 merged changes and 3 of your own".

So edit mode is the switch between the release and the snapshot, and there
is no other control for it (see wrong turn 16).

For a contributor it goes like this:

1. You turn on edit mode, and the line says what you are working from.
2. You make changes, check them, save the file and open a pull request.
3. The pull request is checked and merged.
4. A little later the line counts one merged file more. A new entry of yours
   has its permanent ID and its own page, and the editor offers to empty your
   pending changes, since your file is now merged.
5. You turn edit mode off to see what readers see.

Point 4 is why a site takes in merges by itself (step 2). Without that,
someone has to start the server again before a merged change shows.

Until 11 December 2026 a site had one view: the site on your computer
showed the snapshot with edit mode on or off, and the public site shows the
release. A site with the editor now has both.

## What the research found

### A layer in memory is cheap

I made the layer in the running development server and read pages from it
through the functions that serve the site.

| What | Result |
| --- | --- |
| Making two changes on top of the release | 1 ms |
| Setting up inference over the layer | 20 to 30 ms |
| The first read of the dog synset's page from the layer | 170 ms |
| The first read of the largest synset's page ("person") | 2.0 s |
| A page that was read before | under 1 ms |
| Memory after these reads | about 40 MB more |

One of the two changes made a new sense. It had a page of its own, with the
relations that inference adds (`ontolex:isSenseOf`,
`ontolex:isLexicalizedSenseOf`). A lookup by its label found it in the
layer and not in the release, and its synset listed it.

The direction measured the other half earlier: making 1000 merged changes
takes 0.4 seconds, and a check on top of them takes no longer than one
without.

### Two things have to be right for it to work

Both were found by reading and then tried.

- **Transactions.** The database only answers inside a transaction.
  Theophrastus finds the right database for a graph by the kind of graph, and
  it doesn't know the kind that a layer is. Reads from the layer then fail
  with "Not in a transaction". In the test, a database map named the
  database whose transactions it uses, with one extra key, and whole pages
  came from the layer.
- **Which graph a value is in.** Edit mode only opens a value that is in the
  `dn:` graph. The check joins its graphs in a way that loses this, and a page
  read from such a layer has every value locked. With the graphs joined as a
  view (`GraphView/createUnionGraph`), the page had the same origins as on
  the site today, and the merged value on it could be edited.

### What a database costs

A build takes about three minutes and makes a database of 6 GB. The folder
`db/tdb2` on the development computer holds six of them, since every change
to what goes into a database gives it a new name. With merged changes in the
database, every merge costs one more of each.

### What a release is made of, besides change files

When `to` differs from `from`, the build does more than make the change
files:

- **It runs release code that isn't a change file.** Today that is
  `retype-long-literals!`, which rewrites the `xsd:long` literals of two
  graphs.
- **It writes derived values again for the whole data:** the labels of
  synsets, their short labels, `ontolex:evokes` and `skos:inScheme`. Two of
  these runs are new since the last release (`regenerate-synset-labels!`
  and `regenerate-evoked-synsets!`), so the next release differs from the
  last one in more than its change files.
- **It writes `to` as the version** of each dataset, which the exports and
  the statistics also use.

The layer can't hold any of that. It has the merged change files and the
derived values of what they touch, which `derive!` in db.derived writes for
the check already. One derived value is missing there: the short label of a
synset only comes from the run over the whole data. So after a merged
change to the senses of a synset, the layer shows its old short label.

### What a site keeps from its data

A site works several things out from its data when it starts, and keeps
them:

- **As files in `db/cache/`, by name alone:** the search index, the
  hypernym, hyponym and meronym graphs (see web.instance).
- **In memory, by the database they came from:** whole pages
  (`expanded-entity`), the ancestry of a synset and the lookup of labels.
- **In memory, without the database in the key:** the results of SPARQL
  queries (web.sparql).

All three matter as soon as one server has two views of the data, or swaps
one for another.

### Making the layer again in a running server

On 9 December 2026 I timed what a site has to make again after a merge, in
the running development server:

| What | Time |
| --- | --- |
| The layer and its inference | 20 to 30 ms |
| The search index | 1.6 s |
| The hypernym graph | 1.6 s |
| The hyponym and the meronym graph | under 0.1 s each |

That is a little over 3 seconds. The site already has the function for the
swap: `reset-derived!` in web.instance replaces these structures, and
development uses it when the database is rebuilt. `reset-cache!` in
web.sparql empties the results of SPARQL queries, and the pages that are
kept in memory can be emptied too.

A swap while the server answers requests was not tried, and the times are
from the development computer. They were taken on the plain database. Built
from the layer, the same structures take about twice as long (see "What a
reload costs").

### What a reload costs

Measured on 9 December 2026 in the running development server, once the
reload was built. The computer has 18 cores and the server ran with up to
8 GB of memory, so the public site will be slower.

| What | Result |
| --- | --- |
| A check of a file that hasn't changed, with 12 changes (2 kB) | 0.2 ms |
| The same with 1000 changes (55 kB) | 1.8 ms |
| The same with 5000 changes (281 kB) | 6.6 ms |
| Making 12, 1000 and 5000 changes, with inference set up | 36, 252 and 436 ms |
| A whole reload, for any of the three | about 8 s |
| Ten reloads in a row | 64 s |
| Memory in use after 1, 3 and 13 reloads | 800, 801 and 801 MB |
| Memory of a site without and with merged changes, started anew | 925 and 924 MB |
| The first read of the dog synset's page, without and with merged changes | 80 and 150 ms |

Three things follow:

- **The check costs next to nothing.** Once a minute is 1440 checks a day,
  which is under 10 seconds of work a day at 5000 changes.
- **A reload takes the same 8 seconds whatever the changes are,** on one
  core. The changes themselves are under half a second. The rest is what the
  site keeps from its data: the hypernym graph (3.0 s), the search index
  (3.1 s) and the synset relations (1.2 s) are built again from nothing.
- **Merged changes cost no memory that can be measured,** and a reload
  leaves none behind. Nothing is written to disk. While a reload builds, it
  holds what the site keeps from its data twice, which was 125 MB more on
  10 December 2026. The trial of the jar ran reloads with the 1500 MB of
  the public site (see step 3).

### A buffered db in Theophrastus

The trials above made the layer by hand, with Jena's `Delta`. On 9 December
2026 I built the same thing as a part of Theophrastus, uncommitted in its
checkout: `(theo/buffered db)` is a db that reads from `db` and keeps what
is written to it in memory. For a database, it has the same named graphs.

What it settles:

- **Transactions.** A buffered db finds the database underneath by itself,
  so every read through it has a transaction, also from another thread and
  under an inference Model. A write to it is a read of the database.
- **Origins.** A value has the same origin in a buffered db as in the
  database, and a value written to its `dn:` graph has that graph as origin.
- **Jena's own `BufferingGraph` is not safe as it is.** Its `remove` and
  `clear` go to the graph underneath. The one in Theophrastus buffers them.

What it costs, on a copy of the database:

| What | The database | A buffered db of it |
| --- | --- | --- |
| Making it | | 0.1 s |
| The first read of 30 synset pages | 0.4 to 0.5 s | 1.2 s |
| The first read of the dog synset's page | 36 ms | 127 ms |

So a page is about three times slower on its first read, and still well
under a second. A page that was read before comes from memory either way.

### One server with two views

- **About thirty places read the one database of the site** (`instance/db`):
  the code that serves pages, search, SPARQL and the editor.
- **What a site keeps from its data exists once,** as above.
- **A page already varies by cookie** (`Vary: Cookie`), so a browser can keep
  two views of one address apart.
- **The edit mode cookie only counted in development** when this was
  researched. It now counts on a site with the editor (see step 2).
- **The public site runs with 1500 MB of memory** (`-Xmx1500m` in
  `docker/dannet/start.sh`). Whether two views fit is not measured.

## The plan

### Step 1: a database built from source holds the release

This step was built on 9 December 2026. It repairs the check and removes the
need for the changes repository when a site is built.

- **`to` equals `from` between releases.** `to` in `release.clj` becomes
  `"2026-10-02"`. Setting it to a new version is what produces a release, as
  step 1 of the release workflow in the README already says.
- **The name of a database only follows what goes into it.** While `to`
  equals `from`, the name leaves out the merged file and the hashes of the
  code that only runs for a release: `make-release-changes!`,
  `apply-changes!`, `retype-long-literals!`, `add-in-scheme!`, the
  `regenerate-` functions and the four functions of db.derived. `->dannet`
  then doesn't read the merged file at all. Without this, step 2 would
  rebuild the same database each time it touches db.derived. The naming is
  a function of its own, `->db-name`, which stops at a build step that has
  no hash.
- **The test of the merged file loses three claims and keeps one.** The
  check refuses a change of the wrong form, the merge job gives the IDs, and
  the build stops at a temporary ID or at an entry that exists. "A build
  stops when its changes aren't there" stays, and it needs no folder beside
  the code. The test of the build got one case for an entry that exists,
  which only the data of the merged file had shown before.
- **One case more in the local run of the workflows:** the two real change
  files as pull requests, checked on top of each other. This is the case
  that failed. It has to come before the last cases of the script, which
  leave the main branch broken on purpose.
- **The documents:** the release workflow in the README, the docstring of
  `to`, and the direction, where "the server shows the last release" is then
  true for every site.

One part of the plan was left out. The exports and the statistics were to
refuse to run between releases. But a database that is built between
releases is the release, so its statistics are those of the release, and
working them out again with newer code is a use. The refusal belongs with
the layer, where the numbers would mix the release with merged changes (see
step 2).

Done when:

- the command that failed on 8 December 2026 passes against the site on your
  computer, run in the folder of the changes repository:
  `CHECK_URL=http://localhost:3456/dannet/edit/check clojure -X dk.cst.dannet.change.repository/check :file '"changes/2026-11-27T1406-stray-spaces.edn"'`
- the local run of the workflows passes with the new case;
- the suite passes in a checkout that has no changes repository beside it.

All three held on 9 December 2026. Three more things were tried that day:

- **A build with the merged file out of reach** makes the database, in two
  minutes.
- **A trial build that produces a release,** into a scratch folder, makes
  the merged changes and rewrites the `xsd:long` literals. A second call
  reuses its database.
- **The check leaves the data as it is.** After every check here, the `dn:`
  graph had the same number of triples. A file checked on top of itself is
  refused with the message of the problem that this plan starts from.

What it costs:

- **One rebuild of the database,** about three minutes and 6 GB, on each
  computer. All the edits above change the name, so they go in together.
- **Pending changes in your browser lose their place on pages,** where they
  are changes to a blank node. A rebuild gives every blank node a new label.
  The changes page, the check and the save still work, since they go by the
  place of a node. Save your pending changes as a file first.
- **The site on your computer shows the release** until step 2. Gone from
  its data: the two merged fixes ("faldereb" has its stray space again, and
  the dangling links to the Open English WordNet are back), the rewritten
  `xsd:long` literals, and the synset labels and `ontolex:evokes` values that
  the two new runs wrote.

### Step 2: an editing site has the merged changes in memory

This gives back most of what step 1 takes away, and it replaces the browser
part of piece 8.

The first thing to build is one page of one entity, served from the layer
through the normal route, with a `dn:` value on it that can be edited.
Everything else rests on that. If it doesn't hold, stop there.

Built so far, on 9 December 2026:

- **The layers of the check and the load.** DanNet takes the Theophrastus
  that has `buffered`, and the check and the loading of a file make their
  layers with it. A check takes as long as before, 15 to 75 ms for the real
  change files.
- **The layer on the site.** The database map of a site has its `:dn` graph,
  and with merged changes on top also `:merged` (see `with-merged` in
  web.instance). The five places read `:dn`, and what such a site keeps
  from its data is built in memory. The word "faldereb", whose form a merged
  change corrects, opens for editing on its page. With a trial merged file
  that made a new sense, the sense had its own page and its synset got a new
  label.
- **The setting.** The site and the build get the merged file from the
  `:changes` option, and the fixed path in `dk.cst.dannet.release` is gone.
  The first version of the layer was on whenever the changes repository was
  in the folder beside the code. That made the code know where a data
  repository is, so it was replaced the same day. It cost one more rebuild
  of the database, since the build takes the option.
- **The editor follows the setting,** where it followed the development
  build before (see below).
- **The merged file names its release and its files** (see "The merged
  file" in [change files](/doc/change-files.md)). The merge job takes the
  release from the newest folder in `released/`, which has a folder for 2
  October 2026 now. A site that is starting and the build of a release stop
  at a file for another release, and at a plain change file. A blank node
  that a merged change makes is named after its file and the place of its
  change there, e.g. `_2026-12-09T1500-a-form.0.b1`, so it has the same
  label each time.

- **A running site takes in a changed merged file.** It reads the file once
  a minute (`watch-merged!` in web.instance), and when the changes differ
  from the ones that it shows, it makes the layer again and swaps it in
  (`reload-merged!`). A file that it can't use leaves the site as it is,
  with one warning in the log. So does a reload that fails while it builds,
  since nothing is replaced before everything is built. The next check
  tries again, and a reload ends by warming the pages of the largest
  synsets, as a start does. Tried on the running site with a copy of the
  merged file: one more change file showed on its page after 58 seconds, a
  text that isn't a merged file and a file for another release were each
  refused with one warning, and the real file was taken in again.

- **A browser in edit mode asks before it reuses a response.** Pages,
  lookups, searches and SPARQL answers have `no-cache` in edit mode, and a
  cache time of a day otherwise. Each has an `ETag`, so a browser whose
  copy is still right gets a 304 with no body. One
  interceptor adds the cache headers of the whole site (`->cache-ic` in
  web.resources, with the rule in `cache-control` in web.response). The
  rule gives every file a day as well. A stylesheet or the script had no
  cache time before, so a browser guessed one from the file's date. Tried
  in a browser: in edit mode the second fetch of a page took 300 bytes,
  where the first took 18 KB, and without edit mode the second fetch made
  no request.

- **In production, the `ETag` is known before a response is made.** It is
  made from the request and the generation of the site's data, a number
  that goes up as the last step of each reload (`etag` in web.resources,
  `generation` in web.instance). A browser whose copy is still right gets
  its 304 before the route runs, so an unchanged page costs the server no
  work. That 304 names the request headers of the `ETag` in its `Vary`.
  Without one, Caddy adds a `Vary` that names `Accept-Encoding` alone, and
  a browser then reuses its copy for another language or for edit mode.
  The SPARQL result cache has the database in its key for this, or an
  old result could be confirmed to a browser after a reload. Development
  keeps the hash of the body, since a reloaded namespace changes a response
  there while the data stays the same. Tried on a copy of the local site
  with the option on: the page of the largest synset took 133 ms to make
  and 1 ms to confirm.

Built on 10 December 2026:

- **A check without a base starts from the site's merged changes.** The
  editor sends its changes alone, and the check then makes the merged
  changes of the site first (`check-ic` in web.edit). A base in the request
  takes their place, also an empty one, so the check job still starts from
  the release. Tried on the local site: a change to the corrected spelling
  of "Vig" passed in 20 ms, and was refused with an empty base. A check on
  top of 2000 merged changes took 0.2 seconds.
- **The file and the base have a limit each:** 1 MB for the changes and
  8 MB for the base, each measured as the text of a change file
  (`too-large?` in web.edit). A body of 7.5 MB took 0.3 seconds to read and
  measure.
- **The exports and the statistics refuse a db map with merged changes**
  (`assert-no-merged-changes` in release).
- **The changes page says what the editor works from,** as three facts in
  a grid above its controls: the release, the number of changes merged
  since, and the number of pending changes. The merged files are a list
  that opens at the end of the page. A warning says when the site couldn't
  load its merged file.
- **The changes page offers to remove changes that are merged.** The session
  keeps the name of the file that the changes were saved as, or loaded from
  into an empty list. When a file of that name is merged and one of its
  changes is still pending, a warning has a button that removes all changes
  from the list. The list of merged files has the same button, for a file
  that was renamed. Tried on the local site with a trial copy of the merged
  file: a saved edit of a definition was merged, the site took it in after
  32 seconds, the changes page offered to remove it, and the page of the
  synset then showed the new definition once, as data.

Every bullet of the list below is built now.

- **Theophrastus gets `buffered`** (see "A buffered db in Theophrastus").
  It replaces the three things that DanNet makes by hand today: the copy in
  db.change, and `with-graph` and `graph-db` in db.shapes.
- **One function makes the layer:** a buffered db of the release, the merged
  changes written to its `dn:` graph, and the derived values of what they
  touch. It makes each change with `resolve-change` and names of its own,
  as `pending` does, so that it decides the labels of new blank nodes.
- **The site's database map gets two keys.** `:dataset` stays the database,
  which the check, the compaction and the exports need. `:dn` is the `dn:`
  graph that the site shows, and `:merged` is the list of merged changes.
  `:base` and `:inference` are the layer's. The five places that take the
  `dn:` graph out of `:dataset` today read `:dn`: the search index, the
  lookup of words, the removal, the reference counts and the load. Left
  alone, they would read the release without saying so.
- **A site shows the merged changes when a setting names their file,** and
  only while `to` equals `from`. A build of a release has written the merged
  changes into the database, so a layer on top would make them twice. The
  setting is the `:changes` option of the site, which comes from the
  `DANNET_CHANGES` environment variable. A file that is set and isn't there,
  or can't be read, stops the site at its start.
- **DanNet runs without a changes repository.** Nothing in the code says
  where one is. Without the setting, the site shows the release, and the
  build of a release logs a warning and makes no merged changes.
- **The same setting gives a site its editor:** edit mode, the editor's
  routes and styles, and what a page carries for it. A site is then a plain
  site or an editing site, and nothing in between. Merged changes without an
  editor can't be seen once edit mode picks the view (step 3), and an editor
  without them works from data that is behind. The check route stays on
  every site, since the check job sends its own base.
- **The check keeps starting from the release.** Its base is the one in the
  request, also when that is empty, or the site's own merged list when the
  request has no base at all. The check job always sends one, and the editor
  never does.
- **The base and the file have a limit each.** Today they share 1 MB. Since
  the editor's check then carries no base, a file could pass in the editor
  and be refused as too large on its pull request.
- **The load reads a file against the layer,** so that a blank node it finds
  is the same node that a page shows.
- **The merged file names its files:** each file with the number of its
  changes. Two things need it. A blank node that a merged change makes gets
  a label from the name of its file, the place of its change in that file
  and its own label there. And the editor can tell that a file is merged.
- **The merged file names its release.** A site reads its own release from
  its data and ignores a merged file that names another: it keeps the layer
  it has, and the editor's line says so. A site that is starting has no
  layer to keep, so it stops. Without this, the day of a release
  takes the layer away from a site that still has the old release (see wrong
  turn 10).
- **An editing site builds what it keeps from its data in memory,** from the
  layer, and doesn't read or write `db/cache/` (see wrong turn 18). That is
  about 8 seconds when the site starts and after each merge.
- **The site makes its layer again when the merged file has changed.** It
  reads the file that the setting names once a minute and compares it with
  the list that its layer was made from. A merge reaches your computer when
  you pull the checkout of the changes repository. The new
  layer is made beside the old one. What the site keeps from its data is
  then built again from the new layer, which takes about 8 seconds, and all
  of it is swapped in at the end. A request in that time reads the old
  data, and a reload that fails leaves the site as it was. Only step 3 gives
  each request one view from start to end. The pages that are kept in
  memory are emptied, or they would keep the old layer alive.
- **A merged file that can't be used leaves the site as it is.** If the file
  isn't a change file, or one of its changes can't be made on the release,
  the site keeps its layer and logs why. A site stops over such a file only
  when it is starting.
- **The exports and the statistics refuse a site with the layer on.** They
  would describe the release with the merged changes, under the name of the
  release.
- **A browser in edit mode asks before it reuses a page or a lookup.**
  Other browsers keep them for a day. A page that isn't there is never
  kept: the page of an entry that a later merge makes would otherwise stay
  missing in the browser for a day.
- **The editor says what it works from,** e.g. "the release of 2 October
  2026, with 12 merged changes and 3 of your own".
- **Pending changes that are merged leave the editor.** Once your own file is
  merged and the site has taken it in, the layer has your changes and the
  browser still has them as pending. A new entry would show twice, and saving
  would make it twice: the merged one has a permanent ID and the pending one
  a temporary ID, so no check refuses it. The editor remembers the name of
  the file that it saved, and offers to empty the list when the layer has a
  file of that name. A control on the changes page empties it by hand, for a
  file that was renamed.

Done when, on an editing site:

- a page shows a value that a merged change added, and the value can be
  edited;
- the page of an entry that a merged change made opens, search finds it, and
  a typed ID of it is accepted;
- a removal lists a reference that a merged change added;
- a file that builds on a merged change loads, and its check passes;
- a merged file that arrives while the site runs shows on its pages within a
  few minutes, and a pending change to a blank node of an earlier merged
  file keeps its place;
- after your own file is merged and the site has taken it in, nothing shows
  twice;
- a merged file that is broken, or that names another release, leaves the
  running site as it was;
- a site with the layer off shows the release, and the exports refuse to run
  on a site with the layer on.

### Step 3: one server for readers and editors

The direction has other contributors edit on the public site (piece 10).
Readers there must keep seeing the release, so that server needs both views.
This step comes before piece 10 and can wait until then. It can be built and
tried on your computer, where edit mode works today.

Start by measuring, before any route is touched. Start the server with the
memory of the public one (`-Xmx1500m`), make a layer beside the release from
the REPL as the trial did, and read many pages from both. If they don't fit,
the other way is a second hosted site for editing. It needs its own copy of
the database, since two servers can't open the same one.

This was measured on 10 December 2026, before anything else in this step,
on a site that was started from source with the heap of the public one. The
heap in use was 485 MB with one view, 646 MB with two, and 793 MB with
three, as during a reload. That fits, so the step was built.

A trial on 14 December 2026 measured the jar that production will run. The
image of `docker/dannet/Dockerfile` was built from commit `904cdc32`, so the
site ran on Java 21 and was started by `start.sh` as it is: a heap of
1500 MB, Jena's cache of goals limited to 32768, and no validation at the
start (`--no-bootstrap`). The container had 2 cores and 3.5 GB of memory,
about what the public server has. The volume `dannet-trial-db` had a copy of
a database that was built from source that day: its folder in `db/tdb2`,
and `log.txt`.

```bash
docker build -f docker/dannet/Dockerfile -t dannet-trial .
docker run --memory=3.5g --cpus=2 -p 3456:3456 \
  -v dannet-trial-db:/etc/dannet/db \
  -v "$PWD/bootstrap:/etc/dannet/bootstrap:ro" \
  -v "$PWD/export:/etc/dannet/export:ro" \
  dannet-trial
```

The site ran twice: without `DANNET_CHANGES`, as production will first run
this code, and with `DANNET_CHANGES` naming the `merged.edn` of a mounted
clone of the changes repository, which had 12 changes. Pages were read over
HTTP, four at a time: 3100 synsets and 3100 words, spread evenly over their
IDs. The jar allows one browser 400 pages a minute, so the reads used 50
different `User-Agent` headers. The numbers are the heap that is still in
use after a collection (with `jcmd` in the container: `GC.run` and then
`GC.heap_info`):

| State | Without `DANNET_CHANGES` | With `DANNET_CHANGES` |
| --- | --- | --- |
| After the start | 435 MB | 571 MB |
| After 6200 pages, from each view | 482 MB | 615 MB |
| After both views were read at once | | 613 MB |
| After the 100 largest pages, eight at a time, from each view | 508 MB | 663 MB |
| After the workflow run of the changes repository | 509 MB | |
| The most during a reload | | 985 MB |
| After 8 reloads | | 626 MB |

- **Two views fit in the jar too.** The second view costs about 140 MB. A
  reload needs the most: up to 985 MB, which leaves about 500 MB of the
  heap. The 793 MB from source were three finished views. I measured the
  985 MB while the site built the new view, so they include what the build
  itself needs. Eight reloads left nothing behind.
- **The site answered every page,** including 1000 from the merged view
  during a reload. The collector ran for about 5 % of the time, and nothing
  ran out of memory.
- **The check works on a site without the editor.** Without
  `DANNET_CHANGES`, the site answered `/dannet/edit/check`, and the other
  routes of the editor answered 404. The local run of the workflows
  (`test/workflows.bb` in the changes repository) passed every case against
  it, with `904cdc32` as the commit in `deps.edn`. So the check job can ask
  the public site as soon as this code is deployed there.
- **A site starts in under a minute.** The first page was answered 10 to 15
  seconds after the start. With merged changes, the site had made both
  views and read their largest pages after about 50 seconds.
- **A reload takes 10 to 18 seconds on the 2 cores,** going by the times in
  the log, where the development computer needed 8. The site checks the
  merged file once a minute, so a changed file showed in edit mode 45 to
  110 seconds later.
- **The container used all of its 3.5 GB** in the run without merged
  changes: about 1.7 GB for the JVM, and the rest for the database's files,
  which the kernel keeps in memory while there is room. With both views the
  JVM had about 1.8 GB.
- **Pages from the merged view were slower at first.** On 10 December 2026,
  with one reader, a page that wasn't cached took 17 ms from the release and
  45 ms from the merged view (the median of 300 synsets, in both orders).
  With four readers, 3100 pages took 43 seconds from the release and 174
  from the merged view. The cause is inference on top of the buffered db:
  reading every triple of 1500 synsets through inference took 1.6 seconds on
  the release and 7.5 on the merged view, and 20 against 45 ms without
  inference. Only editors read the merged view in this step, and the editing
  site of today has the same speed.
- **The cause was the union graph of the buffered db.** It searched each of
  the eight named graphs in turn, where the database's own union graph makes
  one search, and inference makes many searches for one page. Two commits of
  Theophrastus changed that, and DanNet names the second one in `deps.edn`.
  Commit `dbcf87c` made the union graph of a buffered db read the union
  graph of the db underneath, leave out what the buffers have deleted and
  add what they have added. Commit `fd9865e` made it read the buffers in
  Java loops, because the sequences that it built for every search took
  longer than the search. On the local site the union graph has the same
  triples as the named graphs for 623 patterns.
- **Pages from the merged view now take about a quarter longer.** On the
  development JVM, which has more memory than the public site, a page takes
  12 ms from the release and 15 ms from the merged view for one reader, and
  the 3100 pages take 35 and 43 seconds with four readers (11 December
  2026). After the first commit alone they took 20 ms and 56 seconds. What
  is left is a look at each of the eight buffers for every search. On the 2
  cores of the trial, 3100 pages took 86 seconds from the release and 112
  from the merged view, once the database's files were in memory.
- **What the trial doesn't cover.** It ran in Docker on a laptop, so its
  times say little about the server. The merged file had 12 changes, and a
  larger one makes the merged view larger. The pages were spread evenly over
  the data, and real visits aren't.

Built on 11 December 2026:

- **A site with the editor has two views.** The database map of a site is
  the release and never has the merged changes (`db` in web.instance). The
  merged view is made beside it (`merged-view`), with its own search index,
  graphs and autocompletion. `release-view` and `editor-view` return the two
  in the same form.
- **Edit mode picks the view of a request.** One interceptor puts the view
  on each request when it arrives (`view-ic` in web.resources), and the
  routes for pages, search, autocompletion, SPARQL, the metadata and the
  relations read from it. A request keeps its view when the merged changes
  are replaced before it is answered.
- **The editor's own routes always read the merged view,** also the check
  without a base, whatever the cookie says. They exist for the editor, and
  the check has to say what the check of a pull request will say.
- **A reload replaces the merged view only.** The pages and the query
  results that were cached from the replaced view are forgotten, and those
  of the release are kept, so a merge doesn't slow readers down.
- **The first check of the merged file is made when the site starts,** and
  it makes the merged view. A site whose merged file can't be used starts
  anyway, shows the release in edit mode too, and says why on the changes
  page. Before this step such a site stopped at its start (step 2).
- **The pencil button loads the page again,** since the two modes read
  different data. The scroll position and the keyboard focus stay where
  they were.
- **The exports and the statistics run on an editing site again,** since
  the site's own database map is the release.

Tried on the local site with the real merged file: without the cookie, the
page of the synset "måne" had the English link that a merged change removes,
and a SPARQL query returned its label as the release has it, `{måne_§1}`.
With the cookie, the link was gone and the label was
`{måne_§1; måneskive_§1}`. No merged change adds a sense there. The synset
has both senses in the release, and the layer derives the label again for a
synset that a change touches. Every answer had `Cookie` in its `Vary`.

The label of the release is the one that is out of date. The build has
derived the label of every synset from its senses since 24 November 2026
(`regenerate-synset-labels!` in db.bootstrap), and the release of 2 October
2026 was made before that. In its data, 203 synsets have a label that their
senses don't give. The merged changes touch two of them, "måne" and "sol",
so edit mode shows the new label for those two and the old one for the
other 201. The next release writes all of them.

Built on 14 December 2026:

- **A site fetches the merged file from GitHub** when `DANNET_CHANGES` is
  the address of the changes repository, e.g.
  `https://github.com/kuhumcst/DanNet-changes`, which has been public since
  that day. It reads the file as the main branch has it, without a clone
  and without git, so a history that is reset can't break it. GitHub serves
  a copy that is up to five minutes old. The path of a file works as before.
- **A fetch that fails changes nothing.** The site keeps the merged view
  that it has, says why on the changes page, and tries again a minute
  later.
- **A visitor has to turn the editor on.** The pencil only shows in a
  browser where the checkbox on the privacy page is ticked, which sets the
  `show-editor` cookie. Edit mode needs that cookie too. The page says what
  the browser stores then. This keeps the editor out of the way of readers
  and protects nothing: the editor's routes answer everyone, since they
  only read.

What this leaves:

- **The scores of the SPARQL similarity functions come from the release in
  edit mode too.** A function isn't told which query it runs in.

The list of the whole step:

- **Edit mode picks the view,** for every route: off is the release, and on
  is the layer.
- **Each request gets its view.** About thirty places read the one database
  of the site today, and they take the view of their request instead.
- **What a site keeps from its data exists once for each view:** the search
  index, the three graphs and the autocompletion.
- **The results of SPARQL queries get the view in their key.** Readers and
  editors would otherwise get each other's answers.
- **Every route that answers from the data varies by cookie,** as pages do
  today, so that a browser keeps the two views apart.
- **The public site fetches the merged file from GitHub,** which needs the
  repository to be public. The copy there can be a few minutes behind a
  merge.
- **Readers come first.** A public site that can't fetch or use the merged
  file starts anyway, shows the release in both views, and says so in the
  editor's line.
- **Downloads stay the files of the release.**

Done when, on one server:

- with edit mode off, every page, search and query answers as the release
  does, also after a merge;
- with edit mode on, the list under step 2 holds;
- the site starts with GitHub out of reach;
- memory stays within the limit of the public site with both views in use.

### Step 4: later, and only when needed

- **The check refuses a base for another release.** The check job would
  send the name of the release that the merged file has.
- **Marks on the values that came from a merged change,** with a link to its
  pull request.
- **The short label of a synset in the layer.**
- **The rank of a merged synset in search.** It comes from a file of the
  release, so a new synset comes last.

## Wrong turns

Each of these looked like the next thing to build.

### 1. Applying merged changes in the browser

This is piece 8 as the direction has it: the browser fetches the merged
file and applies it to the data of each page.

It only reaches the page on the screen. Search, lookups, removals, the pages
of new entries and the values on other pages would still come from the
release, and the direction lists them under "What the browser can't cover".
It also says what closes them all at once: the layer on the server. Building
the browser part first means building it to be replaced.

A trace of the editor's code showed how large the browser part is:

- **No code applies a change to the data of a page.** Only the server makes a
  change, on a graph. The test code that the direction mentions wasn't kept.
- **Merged and pending can't share one list.** About thirty places draw
  tints, buttons and counts from the pending changes, and the functions that
  edit the list cancel and rewrite changes inside it.
- **The page data would need more than values:** the origin of each added
  value, or it is locked; the label of each added resource; and the values
  that the build derives, such as the label of a synset.
- **An entry that a merged change made has no page.** The page of a new entry
  is only served for a temporary ID, and so is everything else about a draft.
- **A removal would be wrong in its triples,** not only in its counts, for an
  entry that a merged change touched.

### 2. Skipping what the site already has

This was my first proposal on 8 December 2026: keep merged changes in the
database, and let the check drop from its base what the site was built
with.

Every merge would rename the database, which costs three minutes and 6 GB,
and gives every blank node a new label. The browser would later need the
same skipping logic. And a site would have to say which merged changes it
holds, which nothing records today.

### 3. Keeping `"SNAPSHOT"` and only not making the changes

The data of a site would call itself "SNAPSHOT" while being the release.
The version is written into the data and read by the exports, so `to` has to
be the release itself.

### 4. Checking on the layer

The check job sends every merged change as the base. On the layer they
would be made twice, which is the problem this plan starts from. The check
always starts from the release.

### 5. Letting a request set the layer

The check gets the merged list in each request, so an editing site could
take its layer from the newest list it has seen. Anyone can call the check.
What editors see would then be whatever the last caller sent.

### 6. A dataset class of our own

Jena lets you write a dataset that answers for the layer and passes its
transactions to the database. Queries reach a dataset by several paths, and
each would have to be right. Naming the database for transactions is a few
lines and was enough in the test.

### 7. Putting the layer under `:dataset`

It looks like the one key to swap. The check needs the release there, and
so do the compaction and the exports. A dataset that isn't the database also
loses its transactions in every function that takes a graph out of it.

### 8. Using the check's way of joining graphs for pages

The check joins the graphs of the layer with `.getUnionGraph`, which is
enough for validating. A page read through it has every value locked in
edit mode, since the origin of a value is lost. The test showed both: locked
with that join, and as today with a view.

### 9. Two inference models in production, unmeasured

Step 3 puts the release and the layer in one server. Inference keeps a cache
for each, and the production machine has little memory to spare. Step 2
avoids the question: an editing site has the layer only. Step 3 starts by
measuring it, before anything is built on the answer.

### 10. The day of a release

Four things can go wrong between the two repositories:

- **The order.** The base of a check is every file in `changes/`. If those
  files move to `released/` before the public site has the new release,
  checks run without the changes that are about to be released. If the site
  changes first, the base is made twice. The second fails loudly, so that
  is the order to follow.
- **A merge during the release.** The build reads the merged file from a
  checkout, and step 10 of the release workflow moves every file in
  `changes/`. A file that is merged in between is filed as released without
  having shipped. The build of a release has to name the commit of the
  changes repository that it read, and step 10 moves the files of that
  commit only. This keeps "name a commit" from piece 7, for the release
  build alone.
- **A layer during the release.** See step 2: the layer is off while `to`
  differs from `from`.
- **A merged file for another release.** At a release the files move to
  `released/`, and the merged file is empty. A site that takes in the merged
  file by itself, and still has the old release, would then show that
  release without the changes that were merged. So the merged file names its
  release, and a site ignores one that names another (step 2). A site reads
  its own release from its data (`owl:versionInfo`), since the image of the
  public site is built before `from` is bumped. The check job can send the
  name too, so that a site refuses a base for another release (step 4).

### 11. Labels of new blank nodes by their place in the merged file

A merged change can make a blank node, e.g. a new form of a word. Made
without care, it gets a random label each time the layer is made, and a
pending change to it loses its place on the page when the site starts
again.

A label from the place of the change in `merged.edn` looks like the fix and
isn't. The file is written whole in the order of the file names, so a file
that lands in the middle shifts every later place. At a release the list
starts again from nothing, and the same place then names another node. The
label has to come from the name of the file (see step 2).

### 12. One size limit for the base and the file

A check takes a body of 1 MB, base included. The twelve merged changes of
today are 2.4 kB, so the limit is near 5000 changes of that kind, and one
removal of a large entry is far bigger. Waiting for the merged file to reach
some size doesn't help: the browser lets through a file of 1 MB on its own,
which with any base is over the limit on its pull request.

### 13. Answers that the browser keeps for a day

A page is sent with a cache time of one day, and so are the editor's lookups
of words and synsets. After a merge, an editor can get an answer from before
it. The check catches an edit that was made on stale data, so this costs
time and no data.

### 14. Fetching the merged file in the browser

The direction has the browser fetch the merged file from GitHub. The
content security policy of the site only lets the browser connect to DanNet
itself, and the repository is private for now. With the layer on the
server, the browser fetches nothing, so neither is in the way.

### 15. New versions of the English data between releases

The editorial rules look up English targets. If the version of the Open
English WordNet in `release.clj` moves between releases, every site that is
built from source checks against other data than the public site, and an
editor's check and a pull request's check can disagree. Such a bump belongs
with a release.

### 16. A second switch for the view

A control that picks the release or the snapshot, beside edit mode, gives
four combinations. Two have no use. The edit tools on the bare release make
changes against data that no check uses. The snapshot without the edit tools
is edit mode where nothing is touched. Edit mode is the switch.

### 17. A webhook from GitHub

GitHub can call a site at each merge. That needs a secret on the server and
a route that GitHub can reach, which the site on your computer doesn't have.
Reading a small file once a minute is enough, and nobody waits longer than
that for a merge to show.

### 18. Calling `reset-derived!` as it is

It is the function for the swap, but it empties `db/cache/`, and the
structures are then written there again, now from the layer. A later start
would read them back, also when the merged file changed while the site was
down, and a site without the layer would read the layer's files. An editing
site builds these structures in memory and leaves the folder alone.

## What changes in the direction

- **Piece 7** gets smaller. Only the build of a release writes merged
  changes into a database, so building a site needs no copy of the merged
  file. An editing site reads it while it runs. The build of a release still
  has to name the commit that it read.
- **Piece 8** changes most. "Fetch the merged file" and "apply the merged
  changes to the data of each page" move from the browser to the server,
  and "send the merged changes with each check" goes away for the editor.
  What stays in the browser: say what the editor works from, and drop the
  pending changes that are merged.
- **"The snapshot on the server"** moves from "Later" to step 2.
- **Piece 10** needs step 3 first. The editor's routes in production are of
  little use on a site that can only show the release.

## Open questions

| Question | My suggestion |
| --- | --- |
| May Theophrastus get `buffered`? | Yes. It is built and tested there, uncommitted. Without it, step 2 needs wrong turn 6. |
| Is the layer on by default on your computer? | No. Decided on 9 December 2026: the link to a changes repository is a setting, `DANNET_CHANGES`, and DanNet runs without one. The same setting turns the editor on. |
| Does the merged file become a map that names its files? | Yes, built on 9 December 2026. A plain change file is no longer a merged file. |
| Where does the merged file get the name of its release? | From the newest folder in `released/`, built on 9 December 2026, with a folder for 2 October 2026. Moving the files at a release changes the name too, so it can't be forgotten. |
| What sets off a new layer? | The site reads the merged file once a minute, built on 9 December 2026. No webhook (wrong turn 17). |
| Do two views fit in the memory of the public site? | Yes, measured from source on 10 December 2026 and on the jar on 14 December 2026 (see step 3): about 660 MB of the 1500 MB heap at most, and up to 985 MB during a reload. Pages from the merged view were two to four times slower, and take a quarter to a third longer than the release since two changes in Theophrastus. |
| What about release code that isn't a change file? | Leave it out of the layer, say so in the editor's line about what it works from, and prefer change files for anything an editor should see. |
| When does the public site get the check route? | Not part of this plan. It needs this branch on `master`. The trial of the jar showed that the check answers on a site without the editor (see step 3). |
