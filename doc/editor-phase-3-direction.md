# Phase 3 of the DanNet editor: change files and pull requests

A proposal of 4 December 2026 for
[issue #194](https://github.com/kuhumcst/DanNet/issues/194). Nothing in it is
decided, and the plan on the issue is unchanged.

## In short

Phase 3 can be built without accounts or stored proposals in DanNet itself. An
edit leaves the browser as a change file, reaches the dataset as a pull request
on GitHub, and reaches a release when the pull request is merged.

The DanNet editor (issue #194) lets you change DanNet's data in the browser.
Today the changes stay in the browser and are lost when the page is loaded
again. Phase 3 is the way from such a change to a release: who can submit a
change, where it is kept, who accepts it, and how accepted changes become a
release.

A first report from 1 December 2026,
["From an edit to a release: options for phase 3"](editor-phase-3-options.md),
went through 15 ways to do this. It recommended sign-in with GitHub and pull
requests opened by a bot for the time when others are invited to edit. This
document describes another direction, which came out of the discussion of that
report. It covers what the direction is, what to build and in what order, what
speaks for and against it, and what isn't settled.

## The direction

Each contributor edits their own copy of DanNet in the browser and sends the
result to a changes repository on GitHub as a pull request. DanNet's server
stores nothing about the edits, so it needs no login, no roles and no store of
proposals.

These words have a fixed sense here:

- A **change file** is a file of changes in EDN, in the format that the release
  build reads today.
- The **pending changes** are the changes that someone has made in the editor
  and not yet sent anywhere.
- The **snapshot** is the last release with every merged change file applied,
  in order.
- A **curator** is someone who can merge a pull request in the changes
  repository.

The first report uses other words: an editor there is a contributor here, a
draft is the pending changes, and an accepted change is a merged one.

The direction has these parts:

1. **The editor is local.** The pending changes are kept in the browser's
   storage. They can be saved as a change file, and a change file can be loaded
   into the editor again.
2. **A pull request is a proposal.** The change file goes to the changes
   repository with a text that says what was changed, why, and by whom. At
   first the contributor uploads the file on GitHub by hand.
3. **A curator accepts it by merging.** CI checks the file of each pull request
   against the snapshot, and a curator merges it when the check is green.
4. **The data is built in the changes repository.** It holds the change files,
   and its CI builds the snapshot from them. A release is a snapshot that gets
   a version.
5. **The editor works from the snapshot.** The browser fetches the merged
   change files, applies them to the data of each page it shows, and sends them
   along with every check. A change is then made from the same values that its
   pull request is checked against.
6. **Sharing unfinished work comes last.** Nothing else depends on it, and a
   file that two people pass between them covers the simple case.

```mermaid
flowchart LR
  subgraph server["DanNet server: stores nothing about edits"]
    check["Check of the rules<br>on the snapshot"]
    pages["Pages and search<br>from the last release"]
  end
  subgraph browser["Browser: one for each contributor"]
    file["Change file<br>saved to disk as EDN"]
    pending["Pending changes<br>kept in browser storage"]
    editor["Editor<br>applies merged changes"]
  end
  subgraph repo["Dataset repository on GitHub"]
    pr["Pull request<br>a change file, and why"]
    merged["Merged change files<br>accepted, in order"]
    snapshot["Snapshot<br>release + merged changes"]
    release["Release<br>a versioned snapshot"]
  end
  editor -->|edit| pending
  pending -->|save| file
  file -->|load| pending
  pending -->|check| check
  pages -->|pages| editor
  file -->|upload| pr
  pr -->|check, merge| merged
  merged -->|fetch| editor
  merged -->|build| snapshot
  snapshot -->|by hand| release
  release -->|deploy| pages
```

The contributor moves a change file from the browser to GitHub by hand, and the
browser fetches the merged change files back. The server shows the last release
and runs the check, and stores nothing about edits.

## What to build, in order

The work is split into pieces. Each can be built and merged alone once the
pieces it needs are done. The change file format, the check and the release
build that reads change files exist already, and they carry most of the work.

The pieces fall in the areas below. Pieces from different areas mostly change
different files, so they can be built side by side.

- **The build:** `db/bootstrap.clj` and the release code.
- **The check:** `db/shapes.clj`, `web/edit.clj` and `web/service.clj`.
- **The browser:** the editor in `web/ui/edit/`, with `change.cljc`,
  `web/app.cljc` and `web/ui/model.cljc`.
- **The changes repository:** a new repository, with no code from this one.

| # | Piece | Area | Needs |
| --- | --- | --- | --- |
| 1 | The build reads every file in the change directory | Build | nothing |
| 2 | Pending changes are kept in the browser and can be saved | Browser | nothing |
| 3 | A change file can be loaded into the editor | Browser | nothing |
| 4 | The check takes merged changes as a base | Check | nothing |
| 5 | The check runs in production | Check | 4 |
| 6 | The changes repository | Repository | 5, and a decision |
| 7 | The release build takes its changes from the changes repository | Build | 1 and 6 |
| 8 | The editor works from the snapshot | Browser | 2, 4 and 6 |
| 9 | New entries get permanent IDs | Build | nothing |
| 10 | Other contributors | Browser | 5, 8 and 9 |

Pieces 2 and 3 both touch the changes page, and pieces 3 and 9 both touch
`change.cljc`, so those three are built one at a time. The decision that
piece 6 waits for is in "Open questions".

On 7 December 2026 none of this code is on `master`. The editor, the change
files and the check are on the branch `feature/editor-foundations`, so every
piece builds on that branch.

What the pieces add up to:

- **Pieces 1 to 3:** one person can make real changes for the next release with
  the editor. A new entry also needs piece 9.
- **Pieces 4 to 6:** a change file can be proposed as a pull request, and CI
  checks it against the snapshot.
- **Pieces 7 and 8:** the release build and the editor both work from the
  snapshot.
- **Pieces 9 and 10:** someone else can make changes and propose them.

### 1. The build reads every file in the change directory

This piece was built on 7 December 2026. The release build read the `.edn`
files in `resources/changes/` sorted by name. Piece 7 has since moved the
files to the changes repository, where a correction to a release is a new
file.

### 2. Pending changes are kept in the browser and can be saved

- **Keep the pending changes in the browser's storage.** This part was built on
  7 December 2026 (`keep-work!` in `web/ui/edit/session.cljc`). The changes are
  in `localStorage`, so they are still there after a reload and in another tab.
  The stored copy names the version of its form. A copy that can't be used is
  moved aside, not overwritten, and the page of the changes says so. A reload
  on the page of a new entry shows the entry again since 8 December 2026: the
  server sends an empty page for its address, which the browser fills from
  the changes.
- **Save the pending changes as a file.** This part was built on 7 December
  2026. A link on the page of the changes downloads them as the text of a
  change file (`change/submission`), named after the UTC time.
- **Show whether the changes are saved as a file.** This part was built on 8
  December 2026. The number of pending changes in the header of a page has an
  exclamation mark before it while the changes differ from the ones that were
  last saved as a file, and the page of the changes says so in words. A mark
  in edit mode is more reliable than a warning on leaving the page, which
  browsers don't always show.

### 3. A change file can be loaded into the editor

This piece was built on 8 December 2026. A field on the page of the changes
takes a change file and adds its changes after the pending ones.

In a file, a change finds a blank node by a pattern, and the editor names the
node by its label on a page. The server turns the first into the second
(`pending` in `db/change.clj`, behind the route `/dannet/edit/load`), since
it already matches patterns for the check and the build. The browser doesn't
match anything against a page, which was the plan at first. A file that is
loaded and saved again has the same text.

A new entry in the file gets another temporary ID when the pending changes
have its ID, since an ID only means something inside its file (piece 9). A
change that is pending already is left out. A file with a change that can't
be made to the data isn't loaded.

Three things are left:

- **The route is only there in development,** like the editor's other routes
  (piece 10). It has the limits of the check already (piece 5), but no quota
  in the rate limit.
- **A file is read against the release.** Once the editor works from the
  snapshot, the route has to take the merged changes as a base, as the check
  does (piece 8).
- **A new entry of a file comes in again when the file is loaded twice,**
  under another ID, since nothing says that the two are the same entry.

### 4. The check takes merged changes as a base

This piece was built on 7 December 2026. The check takes two lists of changes:
the merged ones, which the server applies first and doesn't validate, and the
ones to check. The body of a request is a change file as before, or a map of a
`:base` and the `:changes`. The server then needs no copy of the merged
changes and never contacts GitHub. CI (piece 6) and the editor (piece 8) both
send the merged file this way.

### 5. The check runs in production

This piece was built on 8 December 2026. The check route is the one route of
the editor that the service also has in production. The others stay in
development until piece 10.

Anyone can send the check a file, and the check of a large removal took 47
seconds. So the work on a change file has limits (`limited` in
`web/edit.clj`):

- **A rate limit.** The limiter of the service has one more policy: ten
  checks a minute for each client, beside the 400 requests a minute that the
  pages and the SPARQL endpoint share.
- **One at a time, with a time limit.** The work runs on one thread, four
  calls can wait for it, and the wait and the work can take 120 seconds
  together. The pool and the time limit are those of Theophrastus, which the
  SPARQL endpoint uses too (`txn/executor` and `txn/with-hard-timeout`).
- **A check that stops.** The time limit alone leaves the work running, as
  it does for a query. The check also looks at the time before each resource
  that it validates, so it stops and frees the thread. That is why calls can
  wait for it, where the pools of the SPARQL endpoint have no queue.
- **A size limit on the body** of 1 MB, which also holds the merged changes
  that come with a check (piece 4). The body is read as the SPARQL endpoint
  reads its own (`endpoint/body-text` in Theophrastus).

A refused check is answered with 413, 429 or 503, and the editor says that
the server is busy or that the changes are too large.

The code that the check and the SPARQL endpoint share is in the two
libraries, and no new namespace was needed for it. The SPARQL code had its
own copy of the pool, which is gone. Theophrastus kept its limit on the size
of a body to itself, and made it public for the check.

The time limit was decided on 8 December 2026 from a measurement. The synset
that most others point to is `dn:synset-2119` ("person"), with 1165 hyponyms
and 17,556 references. Checking its removal took 64 seconds on the
development machine, so the limit is 120 seconds. The other numbers are first
picks: one thread, four waiting, 1 MB and ten a minute.

One thing is left. One client can keep the thread busy with slow checks,
since the rate limit counts requests and not time. The SPARQL endpoint has a
cap on what one client runs at once, which the check could get too.

Memory is not a problem. During that check, the memory in use after each
garbage collection stayed within 10 MB of what it was before, so production's
heap of 1500 MB is enough for it.

### 6. The changes repository

Change files then live apart from the code.

The repository was built on 8 December 2026. It is
[kuhumcst/DanNet-changes](https://github.com/kuhumcst/DanNet-changes) on
GitHub, private for now, with a checkout in the folder `DanNet-changes` beside
the code. It has:

- **`changes/`** for the change files of the next release, and **`released/`**
  for those of earlier releases. Every accepted file stays in one of the two,
  so the files say which IDs are taken, and the merge job needs no database.
- **A check of every pull request** (`check.yml`). It refuses a pull request
  that touches anything but one new file in `changes/`. It then posts the file
  to the check route of the site (piece 5), on top of the merged changes. A
  change that can't be made stops the pull request, and so does a broken
  rule. A rule that only warns doesn't. The name of the file has to be the
  time it was saved at, and to sort after the merged files.
- **A job at each merge** (`merge.yml`). It gives the new entries of the
  merged file their IDs (piece 9) and writes every merged change as
  `merged.edn`, which the editor and a check start from. It has to be a file
  in the repository, since GitHub doesn't let a browser on another site fetch
  a release asset (see "What was measured").
- **A pull request template:** what was changed, why, and who made the
  changes.
- **A README** on how to propose a change.
- **A local run of both workflows** (`test/workflows.bb`, for Babashka). A
  bare repository in a temporary folder stands in for GitHub, and a site on
  the same computer answers the check. The script runs the steps of the
  workflows, as the main branch has them, on about thirty pull requests and
  merges, and says whether each went as expected.

The jobs themselves aren't in the repository. They run DanNet's code at a
commit that `deps.edn` names (`dk.cst.dannet.change.repository`), so the IDs
and the check are written in one place.

The check job runs the workflow and the code of the main branch, never those
of the pull request, and takes nothing from the pull request but its one file.
A pull request can come from anyone, and its file is only read as data. A
file that isn't a change file fails its job with one line that says so.

What is left before it works on GitHub:

- **Make it public,** once the workflows have run there. The release build
  can't fetch from a private repository (piece 7).
- **Deploy the check** (piece 5) to production, which the check job calls.
- **Leave the changes that a site has already out of the base.** The check
  job sends every merged change as the base, and the site makes them on top
  of its data. But a site that is built from this code has the merged
  changes in its data already, since the build makes them whenever a release
  is in progress. The base then fails at its first change. This showed on
  8 December 2026, when the two real change files moved into the repository.
  "The direction" above says that a server shows the last release, and the
  build doesn't work that way. Either the check leaves out the changes that
  its site was built with, or a site's database stops at the release.
- **Protect the main branch,** so that only a pull request with a passed
  check can be merged. Two settings matter:
  - *Branches have to be up to date before a merge.* A check runs when a
    pull request is opened or updated, not when main moves. Without the
    setting, a pull request that passed before another merge can be merged
    on its old result. The local run shows what follows when the two
    conflict: the merged changes can't be made, so every later check fails
    until a curator repairs main.
  - *The merge job may push to main.* It commits the IDs and `merged.edn`
    there itself, which a rule that asks for pull requests would refuse.
- **Try the check on GitHub.** The merge workflow ran there on the first
  push, on 8 December 2026: the push started it, the actions that set up Java
  and Clojure worked, and the job fetched DanNet's code at the commit that
  `deps.edn` names. It had nothing to commit, so its push to main is still
  untried. So is the check workflow, which needs a first pull request.
- **Decide the licence line.** The README and the template say nothing about
  a licence for now (see "Open questions").

### 7. The release build takes its changes from the changes repository

This piece was built on 8 December 2026, against the local folder. The build
reads `merged.edn` at the place that `changes` in `release.clj` names, and it
stops when the file isn't there or isn't a change file. The two change files
that were in `resources/changes/` are in `changes/` of that folder,
named after the times of their commits. The build reads the same twelve
changes as before, so the database keeps its name.

One file has a second use: production runs from a jar, and a folder inside a
jar can't be listed, so the build as piece 1 left it only worked from source.

What is left:

- **Name a commit.** Once the repository is on GitHub, `changes` becomes the
  address of `merged.edn` at a commit. A build is then repeatable, and taking
  in new merges is a change of one line.
- **Keep a copy on disk,** beside the other datasets and named after the
  commit, as the build does for the English datasets (`download-to-file!`).
  A start of the site then doesn't need GitHub.
- **Do both before this branch goes to `master`.** The tests on GitHub and the
  production image have no folder beside the code.
- **Pin the code.** The changes repository names the commit of DanNet's code
  that a release is built with, so a change in the code can't change the data
  unnoticed.
- **A built snapshot comes later.** The changes repository can build a database
  or RDF files from the merged file and publish them when someone needs them
  (see "Open questions").

### 8. The editor works from the snapshot

A change is then made and checked against the same data as its pull request.

- **Fetch the merged file** when edit mode starts. In production, the content
  security policy has to allow it (see "Possible challenges").
- **Apply the merged changes to the data of each page,** before the pending
  changes. A page's data already holds what a change needs: the values of the
  entity, and each of its blank nodes with its own values.
- **Send the merged changes with each check,** as the base of piece 4, and
  with each file that is loaded (piece 3).
- **Write the base into a saved file:** the release, and the last merged change
  file that the changes were made on. A file that is loaded later can then be
  compared with the current snapshot. The copy in the browser's storage gets
  the same base, so that the editor can say when the data has changed under
  the changes that it keeps.
- **Drop the pending changes that are merged.** Saving them again would make
  their new entries twice (piece 9).
- **Say what the editor is working from,** e.g. the release of 2 October 2026
  with 14 merged changes.

### 9. New entries get permanent IDs

This piece was built on 7 December 2026. A new entry keeps its temporary ID,
such as `dn:new-synset-1`, in the browser and in a saved change file. The ID
only means something inside its own file, so two files can both have it.

A file is accepted as a change of the next release when its pull request is
merged (piece 6), with `accept-files!` in `change/repository.clj`. It gives
each new entry the next number of its kind, e.g. `dn:synset-e12`, where the
`e` keeps the numbers apart from the ones that come from DSL. The next number
follows the highest one in the accepted files, of this release and of the
earlier ones, so no count is kept that could get out of step with them.

A temporary ID has one form: `new-`, the kind of entry and a number. Any other
`dn:` ID that starts with `new-` is refused as a change of the wrong form,
since the merge couldn't give it a permanent ID.

The build still refuses a temporary ID, so it stops at a file that isn't
accepted. The build and the check also refuse a change that makes an entry
whose ID the data already has. Two files that are accepted apart, e.g. on two
branches, can get the same ID, and without this they would end up as one
entry. The tests look for two such files as well. That needs no database, so
the clash shows in a pull request before the merge.

An ID made in the browser was the alternative. Without one place that gives
the IDs, only a random part or the time to the second keeps two contributors
from making the same ID, and such an ID says little about the entry.

Two things follow:

- **A new entry can't be changed from another file** until its own file is
  accepted, since it has no ID that the other file can name.
- **Changes that are saved again after their file is accepted make the entries
  twice,** under new numbers, and nothing catches that. The editor has to drop
  the changes that are merged (piece 8).

### 10. Other contributors

Someone else can then make changes and propose them.

- **Serve the rest of the editor's routes in production.**
- **Link from the editor to GitHub's page for adding a file** to the changes
  repository. For someone without write access, GitHub makes a fork and a pull
  request from that page.
- **Say in the editor what becomes public:** the changes, the reason and the
  contributor's GitHub account.

### Later

- **Review in the editor.** A curator loads the change file of a pull request
  and sees its changes on the pages. This needs nothing beyond pieces 3 and 8.
- **Changes made by a script.** The script writes a change file, and both go in
  the pull request.
- **Submitting without leaving the site.** Either the browser talks to GitHub
  with the contributor's own token, or a bot on the server opens the pull
  request. The first puts a token in the browser, and the second brings back a
  login on the server. Both can wait until the upload by hand is shown to be a
  barrier.
- **Shared work.** Two people can pass a file between them, or push to the
  branch of one pull request. Live sharing needs a server that passes changes
  between browsers, and probably a login. A CRDT can merge two lists of
  changes, but it can't choose between two values for one field, so the design
  question is what a conflict looks like in the editor.
- **The snapshot on the server.** The server can hold the release with the
  merged changes applied in memory. This closes the gaps of piece 8 at once (see
  "Possible challenges"), and the browser no longer has to apply the merged
  changes itself.

- **A backup of the pending changes on the server.** This is not decided. The
  browser's storage can be emptied without the contributor doing anything,
  e.g. by Safari when the site hasn't been used for seven days. The changes are
  then gone, unless they were saved as a file. A backup would work like this:
  - The browser sends the pending changes to the server when they change. The
    server keeps the latest text in a file under a random key, and sets a
    cookie with the key. A cookie that the server sets isn't deleted with the
    storage.
  - When the storage is empty and the cookie names a backup, the browser takes
    the backup up.
  - A link with the key opens the same changes in another browser. That also
    covers handing work to a colleague.
  - A backup that nobody has touched for some months is deleted.

  It costs a route that writes, with a size limit and a rate limit, a folder
  on the production machine that has to be cleaned, and a line on the privacy
  page. It is also the first thing that the server stores about an edit. It is
  worth building if invited contributors lose work this way, and not if saving
  a file turns out to be enough.

### Left out

- **A copy of the pending changes on the server for each browser.** The rate
  limiter tells browsers apart by IP address and two request headers. Several
  people can share those, and they change when someone moves to another
  network. It would also be the first thing the server stores about an edit.
  A cookie with a key avoids the first problem (see the backup under "Later").

## Pros and cons

The direction trades a login and a store on the server for a file that the
contributor moves by hand.

### For

- **No accounts in DanNet.** The server needs no login, sessions, roles or
  secrets. GitHub is the account, the place of review, the history and the
  mail.
- **The server stores nothing about edits.** There is nothing to back up, and
  the stored database stays read-only.
- **One format from the editor to the release.** The editor, a script, the
  check, CI and the release build all read or write a change file. What is
  built for one of them serves the others, e.g. loading a file also gives
  review in the editor.
- **A proposal can't harm the data.** A change only reaches a release through a
  check and a merge.
- **A stale change is refused.** A change has to match the data exactly once,
  so two changes to one value can't both go in.
- **Review is public and keeps its history:** who proposed, who merged and what
  was said.
- **The data has its own repository.** A change made by a script goes the same
  way as one made by hand.
- **It can be built in small pieces.** Pieces 1 to 3 are useful to a single
  contributor, and each later piece adds to them without replacing them.

### Against

- **A contributor needs a GitHub account and has to move a file.** That is a
  lot to ask of a lexicographer.
- **It reverses the plan on issue #194.** The plan has login through WAYF, says
  that invited researchers shouldn't need a GitHub account, and set aside pull
  requests on GitHub as the way to edit change files.
- **Proposals and their authors are public,** and the history of a git
  repository is permanent.
- **Review happens on GitHub at first.** A curator reads EDN in a diff until
  the editor can load a pull request.
- **Unfinished work is in one browser.** Another machine doesn't have it, and
  clearing the browser's data removes it, unless it was saved as a file.
- **The editor only shows part of the snapshot.** Search, lookups and removals
  still use the last release.
- **Applying a change is written twice:** once for the stored data on the
  server, and once for a page's data in the browser. Where the two differ, a
  change looks right in the editor and fails the check.
- **Anyone can call the check** once the editor is public.
- **It depends on GitHub for accounts, review and CI.** The data itself is
  files in git, which any host takes.
- **Readers of the site still wait for a release** to see an accepted change.

## Open questions

The picks are suggestions. A pick is only decided where the table says so.

| Question | Suggested | Needed before |
| --- | --- | --- |
| Is the editor branch merged to `master` before the pieces are built? | Yes, when the branch is ready for it. Each piece can then be a short branch with its own pull request. Otherwise the pieces are commits in a row on one branch. | Piece 1 |
| What accepts a change file once it is a pull request? | Decided on 8 December 2026: a job that runs when the pull request is merged, so the IDs are given in the order of the merges. | Piece 6 |
| Where is the changes repository, and who can merge? | In the same GitHub organisation as the code, with one curator at first. | Piece 6 |
| What does CI run to check a pull request? | Decided on 8 December 2026: the site's check route, which then goes to production before the rest of the editor. | Piece 6 |
| What is a snapshot that others can fetch: a database, RDF files, or only the merged change files? | Only the merged file at first. A database is built when someone needs one. | Piece 6 |
| Who names a change file, and what decides the order? | The editor names the download with the UTC time, CI checks the name, and the build reads the files by name. | Piece 6 |
| Does a broken rule block a merge? | A violation does and a warning doesn't, as in the release build today. | Piece 6 |
| Are the change files of a release kept? | Yes, moved to a directory named after the release. | The first release from the changes repository |
| How does a snapshot become a release? | By hand, when a curator decides. One command then does the build, the exports and the GitHub release. | The first release from the changes repository |
| What happens to open pull requests and saved files at a release? | CI checks the open pull requests again. The editor warns when a loaded file names an older release. | Piece 8 |
| May contributors be asked to have a GitHub account, and may their proposals be public? | Yes for the first group, once it is clear what KU requires. | Piece 10 |
| Which licence covers a contribution? | Not decided. CC BY-SA 4.0 is the licence of the data, and the README and the pull request template of the changes repository say nothing yet. | Piece 10 |
| How does someone without a GitHub account contribute? | They send a saved file to a curator, who opens the pull request. | Someone asks |
| What does a conflict look like when two people share pending changes? | No pick yet. | Shared work |

## Possible challenges

One part will likely take more work than it seems to: keeping the browser and
the server in agreement about what a change does. Loading a file into the
editor was expected to be another, until piece 3 left the matching to the
server.

### In the editor

- **Loading a change file.** A change that finds a blank node by a pattern
  has to be matched against the data, to learn which node it means. That is
  the reverse of what saving does. Piece 3 does it on the server, which
  matches the pattern against the stored graph as the check does.
- **Two ways of applying a change.** The server matches a pattern against the
  whole stored graph. The browser would match it against the data of one page,
  which has blank nodes one level deep. A pattern that reaches further can't be
  matched there.
- **The first render of a page.** The server renders each page from the last
  release, and the browser takes over that HTML. A page with merged or pending
  changes applied differs from it, so they have to be applied after the first
  render.
- **A merged change that doesn't match a page,** e.g. on a page that the
  browser cached before a release. The editor should say so and not guess.
- **Fetching from GitHub.** GitHub lets a browser on another site fetch a file
  from a public repository. DanNet's own content security policy is in the way:
  in production it only lets the browser connect to DanNet itself. Either the
  policy names GitHub's address, or the server passes the merged file on.

### What the browser can't cover

The browser can only apply merged changes to the page it shows. These still
come from the last release:

- **Search, autocompletion and the editor's lookups** of words and synsets. A
  word that a merged change added isn't found, and a removed one still is.
- **Removals.** The server lists the triples of a removal and counts what
  refers to the entry. For an entry that a merged change touched, that list is
  out of date.
- **Values on other pages,** e.g. the label of a synset that is made from a
  changed word, and the other end of a changed relation.
- **SPARQL, diagrams and downloads.**

These gaps matter most when a contributor builds on a merged change, e.g. a
relation to a synset that a merged change added. The snapshot on the server
closes all of them (see "Later").

### On the server and in CI

- **A slow check.** In the first report, checking the removal of the largest
  synset took 47 seconds. A public route needs a time limit, and CI needs a
  longer one than the editor.
- **A growing request.** Each check carries every change merged since the last
  release. Applying them is fast, but the size limit on the body has to allow
  for them.
- **Memory.** Production runs with a heap of 1500 MB. The check runs one at
  a time and holds little (piece 5). A large base of merged changes under it
  hasn't been tried.
- **Two green pull requests that don't agree.** Both pass against the same
  snapshot, the first is merged, and the second is now stale. CI has to check
  the open pull requests again when the merged file changes.
- **Two repositories that need each other.** The changes repository builds with
  a pinned commit of the code, and the code project fetches the snapshot. The
  order of a release across the two has to be written down.
- **A build in CI.** According to the first report, a free runner on GitHub has
  16 GB of memory and a 14 GB disk, and one release database was 16.9 GB before
  compaction. A build may not fit.

### Not tried

- Applying merged changes to a real page in a browser. The test used hand-made
  data in the form of a page and ran in Clojure.
- Merged changes that find a blank node, sent ahead of the pending changes in a
  check.
- A large removal on top of many merged changes.
- GitHub's page for adding a file, used by someone without write access.
- Fetching the merged file from GitHub in a real browser. The headers were only
  read with curl (see "What was measured").

## What was measured

Applying merged changes is cheap, and validating them again with every check is
not. That is why the check takes them as a base, which the server applies and
doesn't validate (piece 4).

| What | Time |
| --- | --- |
| Applying 1000 changes to the stored data in memory, without validating | 0.4 s |
| Applying 3000 changes the same way | 0.5 s |
| Checking one change against the release | 17 ms |
| Checking one change with 1000 changes already applied | 18 ms |
| Checking 1001 changes, all validated | 4.0 s |
| Checking 3000 changes, all validated | 10.0 s |
| Applying one change to the data of one page, without a database | 0.5 ms |

All but the last are one-off runs in the development server in December 2026,
read-only. Their changes were generated for the test, and each replaced one
definition. The last used a real change that finds a blank node, on hand-made
data in the form of a page. The code of the runs isn't kept in the repository.

The two change files in `resources/changes/` were also merged without a
database. They hold 12 changes. Ten only name resources and add up to one
change of 17 removals and 8 additions. Two find a blank node by a pattern and
have to stay as they are, in order.

GitHub's headers were read once with curl on 4 December 2026, on another
project's public repository. A raw file in the repository came with
`access-control-allow-origin: *`, which lets a browser on any site read it. A
release asset came without that header.
