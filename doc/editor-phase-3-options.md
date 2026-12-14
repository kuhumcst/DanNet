# From an edit to a release: options for phase 3

A report of 1 December 2026 for
[issue #194](https://github.com/kuhumcst/DanNet/issues/194), on login,
storing proposals, curation and releases. Nothing in it is built or
decided, and the plan on the issue is unchanged. Claude wrote it for Simon
Gray, so "I" in the text is Claude and "you" is Simon.

A later proposal, [editor-phase-3-direction.md](editor-phase-3-direction.md),
describes another direction that came out of the discussion of this report.

## How to read this

The document has two parts.

- **The overview** comes first. It has the ideas, the steps, the
  scenarios, my recommendation and your decisions, without the detail.
  Reading it is enough to discuss what to do.
- **The details** are sections 1 to 10. They are for looking things up:
  each step with its alternatives, each scenario followed through, and
  what I checked.

| Section | What is in it |
|---|---|
| 1 | What the code and the plan settle today |
| 2 | Who the design serves, and what can go wrong |
| 3 | The change file, and what travels with it |
| 4 | Each step with its alternatives |
| 5 | Fifteen scenarios, each followed from an edit to a release |
| 6 | Pieces that can be built alone |
| 7 | Security, privacy, licence and the dependence on GitHub |
| 8 | What the picks reverse in the plan |
| 9 | What was set aside |
| 10 | What was checked, and the sources |

Options in the details have short codes, e.g. I4 for a way to sign in and
S4 for a store. The overview doesn't use them.

## Overview

### The question

The editor works, but its changes never leave the browser. Phase 3 is the
rest of the way:

1. **Login.** Who is this person, and what may they do?
2. **Storing.** Where does a proposal go when it is submitted?
3. **Curation.** Who looks at it, and how is it accepted?
4. **Releases.** When does an accepted change reach the data that people
   see and download?

On the way, a change is first a draft, then proposed, then accepted and
at last shipped in a release.

A few words have a fixed sense here:

- A **change file** is a file of changes in EDN, in the format that the
  release build reads today.
- A **proposal** is a change file that someone has submitted and no one
  has accepted yet.
- An **editor** makes proposals. A **curator** accepts or rejects them.
- The **store** is where proposals are kept.
- A **layer** is a list of changes made on top of a database in memory,
  without writing to it.

### Four ideas

Most of the document follows from four ideas.

1. **Everything meets at the change file.** The editor makes change files,
   and the check and the release build read them. That format exists. So
   login, storing, review and releases can be separate pieces that only
   share a file. A piece built for one purpose then serves the next, e.g.
   a preview made for curators also shows a file that a script wrote.
   (Section 3)
2. **Editors and curators don't need the same login.** A proposal changes
   nothing until a curator accepts it and a build validates it. Someone
   who poses as an editor can only waste a curator's time and some CPU.
   So an editor can come in by something as light as a link, and only a
   curator needs a real sign-in. (Section 2)
3. **The status of a change can be where its file is.** With git, a
   proposal is a file on a branch, an accepted change is a file on
   `master`, and a shipped change is a file in a tagged release. Nothing
   stores a status, so nothing can get out of step. GitHub adds who,
   when, discussion and mails. (Sections 4.5 and 5.2)
4. **The database can be the release with changes on top.** The check
   already sees the data this way: it lays the changes over the stored
   graph in memory and reads the result. The site could read its pages
   the same way. An accepted change would then show within minutes, and
   nothing would be built. I measured it, and it is fast. It is the most
   promising of the radical ideas. (Section 5.5)

### The steps at a glance

Section 4 takes each step with its alternatives. This is the short form.

| Step | The question | What I'd pick | Details |
|---|---|---|---|
| Drafts | Does a draft survive a reload or a login? | Signing in comes before the first edit. Keeping drafts in the browser is a small extra. | 4.1 |
| Identity | How does someone sign in? | With GitHub at first. A lighter way in for editors without an account later. | 4.2 |
| Roles | Who is an editor, and who is a curator? | Curators by their permission on the GitHub repository. Editors by a list. | 4.3 |
| The page | How does a cached page know who is signed in? | Pages stay the same for everyone, and the app reads a cookie. | 4.4 |
| The store | Where does a submitted proposal go? | A file on your machine now. A pull request that a bot makes in production. | 4.5 |
| The repository | Which one, and who merges? | The code repository while you're the only curator. | 4.6 |
| Review | Where does a curator look and decide? | On GitHub, with a preview on DanNet. A queue in DanNet later. | 4.7 |
| The check | When does it run, and against what? | At submit and live on the preview, against the last release for now. | 4.8 |
| Accepting | In what order, and how do new entries get IDs? | By file name. IDs made in the browser. | 4.9 |
| Releases | How do accepted changes reach a release? | The build reads the whole directory. The release becomes one command. | 4.10 |
| Feedback | How does a proposer hear back? | Through GitHub's mails. | 4.11 |

### The scenarios at a glance

A scenario is one whole way of doing it. Section 5 follows fifteen of
them from an edit to a release. The first four are the plain choices of
where the write side lives. Each of the others changes one assumption.
They are there for inspiration as much as for choosing, and most can be
added to another.

| | Scenario | In one sentence | My view |
|---|---|---|---|
| 1 | A file or a link | The editor writes a change file, and you move it. | Start here. |
| 2 | Pull requests by a bot | Editors sign in with GitHub, and the server opens a pull request for each proposal. | The base I recommend. |
| 3 | Issues and an Action | Submitting opens a pre-filled GitHub issue, and GitHub's own automation writes the file. | Possible, but fragile. |
| 4 | DanNet's own write side | WAYF, a store on the server and a queue in DanNet, as the plan is written. | The most work. |
| 5 | The release with changes on top | The site reads the release with the accepted changes laid over it in memory. | Look at next. Measured. |
| 6 | Every merge is a release | A build runs for each merge, and the site switches to it. | Later. Heavy to run. |
| 7 | Edit first, review after | A trusted editor's change goes in at once, and curators patrol. | For a larger community. |
| 8 | The dataset is text in git | The data lives as sorted text, and a change is a diff. | A different project. |
| 9 | The log is the product | Change files are kept, and every entity page shows its history. | Cheap. Keep the files. |
| 10 | Layers from others | A research group publishes its own changes on top of a release. | Later, on top of 5. |
| 11 | Other makers | Agents and tables make change files, and anyone can report a problem. | The problem report can go live now. |
| 12 | Curation by exception | Rules accept the safe changes, and curators see the rest. | For a larger community. |
| 13 | An editor is a key | The browser signs proposals with a key, and no account is needed. | The best light way in. |
| 14 | The browser talks to GitHub | The app in the browser makes the pull request itself. | No advantage. |
| 15 | Wikibase | An existing platform does the editing. | Doesn't fit. |

### What I'd do

1. **Now.** The build reads every file in the change directory, and
   submitting writes a file on your machine. The editor then makes real
   changes for the next release, with you as the curator.
2. **Next.** A preview of any change file, and the release as one command.
   A link for reporting a problem on an entity page can come at any time.
3. **When others are invited.** Sign-in with GitHub, proposals as pull
   requests that a bot makes, and review on GitHub with the preview on
   DanNet.
4. **When someone needs it.** A queue in DanNet for curators who don't use
   GitHub, and a light way in for editors without an account.
5. **Soon, as three small experiments.** The release with the accepted
   changes on top (section 5.17).

Section 6 lists this as twelve pieces that can each be built alone.

### What you decide

None of these is needed for step 1.

| | Decision | My pick | Needed before |
|---|---|---|---|
| 1 | May editors be asked to have a GitHub account? | Yes for the first group, with a second way in later. | others are invited |
| 2 | May proposals and their proposers be public? | Yes, said plainly at sign-in. | production sends proposals to GitHub |
| 3 | Which repository holds proposals, and who merges? | The code repository now. A repository of its own, or a bot that merges, later. | the first curator who isn't a developer |
| 4 | How are the IDs of new entries made, and what do they look like? | Made in the browser, so that no ID is ever temporary. | the first release with a new entry |
| 5 | Where do lexicographers review? | On GitHub with a preview on DanNet first. A queue in DanNet later. | the first such curator |
| 6 | Does a broken rule block a submit? | Yes. A warning doesn't. | production sends proposals to GitHub |
| 7 | Are shipped change files deleted or kept? | Kept, so that a history stays possible. | the first release after step 1 |
| 8 | What is the second way in? | Invite links or keys for editors. WAYF if KU's sponsorship is easy. | someone without a GitHub account |
| 9 | May the site show accepted changes before a release? | Yes, once the three experiments hold. | the wait hurts an editor |

## 1. What is settled today

The details start here. This section lists what the code and the plan
already settle, which the later sections take as given.

### In the code

- **A change file is a vector of changes in EDN.** The release build reads
  the files in `resources/changes/` with `db.change/read-changes`, which
  uses `clojure.edn` with two tag readers. In `db/bootstrap.clj`,
  `release-changes` names the two files it reads.
- **The build validates before it writes.** A stale change, a broken
  editorial rule or a temporary ID stops `apply-changes!`, which makes all
  changes in one write transaction. The changes only run when `to` differs
  from `from` in `dk.cst.dannet.release`.
- **The submit button already makes the text of a change file**
  (`change/submission`). The check route, `POST /dannet/edit/check`, takes
  that text and returns what the shapes say.
- **The editor's routes exist in development only** (`web/service.clj`).
- **Pending changes live in an atom in the page** (`web/app.cljc`). A full
  page load loses them, since nothing writes them to the browser's storage.
- **The service has no sessions, no CSRF protection and no route that
  writes data.** Its cookies hold preferences. Pages are cached for a day
  as `private` with `Vary: Cookie`.
- **Production can't build a database.** It runs with `--no-bootstrap` and
  a 1500 MB heap on a machine with 3.6 GiB of memory. Docker Compose
  publishes port 3456 beside Caddy.
- **A release is ten manual steps** in the README. A build takes four to
  nine minutes with an 8 GB heap. The compacted database is 4.4 GB, and the
  release assets are at most 31 MB each. The database reaches production
  over SFTP.
- **The repository is public,** in an organisation on the free plan. The
  `master` branch isn't protected. CI runs the fixture tests without a
  database.
- **The code is under MIT** (`LICENSE`), and the data is under CC BY-SA 4.0.

### In the plan

- Accepted changes arrive with the next release, and the live database
  stays read-only between releases.
- Changes are made in order, and each has to match exactly once.
- A new entry has a temporary ID until a curator accepts it.
- A proposal is stored with who proposed it, next to the change rather
  than in it.
- Login goes through WAYF, and invited researchers shouldn't need a GitHub
  account. This report reopens both.

## 2. What the design has to serve

Who uses the editor, and what a false login could cost, decide how much
login and review are needed.

### Who uses it, in stages

1. **You,** today: developer and curator in one person.
2. **Colleagues at CST:** a handful of trusted lexicographers who may not
   use GitHub.
3. **Invited researchers,** in Denmark and abroad: more people, whose
   proposals need review.
4. **Anyone,** perhaps never.

I assume tens of people at most and a few proposals a day. Nothing below
depends on more than that.

### What can go wrong

- **Someone poses as an editor.** They can send proposals that a curator
  rejects, and they can make the server run checks. The check of a large
  removal took 47 seconds (`dn:synset-43760`), so the cost is CPU and a
  curator's time. No data changes.
- **Someone poses as a curator.** They can accept wrong data for the next
  release. The build still validates it, a person still cuts the release,
  and the history shows and reverts it. This is the login that has to be
  strong.

So the two logins don't have to be the same thing. An editor can be
identified by something as light as a link, while a curator signs in
through a real provider.

### What "simple" means here

- Few things to keep in mind, and each fact in one place.
- Values rather than places: a status that is derived can't get out of
  step with the thing it describes.
- Each piece useful alone, and each decision cheap to change.

## 3. The change file

Everything in phase 3 does one of four things to a change file.

| Role | Today | Later |
|---|---|---|
| Makes one | the editor, you by hand | scripts, fixes from the irregularity queue, the MCP server |
| Reads one | the check, the release build | a preview, a marker on entity pages, release notes |
| Moves one | nothing | the file system, git, the GitHub API |
| Says who may | development mode | a login and a role |

Anything that makes a change file works with anything that reads one. A
preview built for curators also reviews a file from a script, and a store
built for the editor also takes a fix from the irregularity queue.

### What a proposal carries besides its changes

A proposal also has a proposer, a time, a reason, the release it was made
against and the check's result when it was sent. Where they go:

| | Place | Notes |
|---|---|---|
| M1 | Git: author, date and message of the commit | Nothing in the file. Only with a git store. |
| M2 | Metadata on the vector, `^{:by ... :base ...} [...]` | I checked that `clojure.edn` keeps it and that the value read is the same vector, so every reader of today still works. That is literally "next to the change rather than in it". Metadata is a feature of Clojure's reader and isn't in the EDN spec. |
| M3 | A map around the changes | Every reader has to unwrap it, and the release format changes. |
| M4 | A second file beside the first | Two files to keep together. |
| M5 | A comment header | For people only. The two existing files explain themselves this way. |

M1 for who and when, and M5 for why, cover a git store without a new
format. M2 is there when a store without git needs the proposer, or when
the base release should travel with the file.

### File names and order

The build makes changes in the order of the files. A name that starts with
the UTC time of submission, made by the server, sorts in that order and
can't collide in practice, e.g. `2026-12-01T1432-hund.edn`. Section 4.9
discusses the other ways to order.

## 4. The steps, with alternatives

Each step starts with its question and my pick in short. A table of the
alternatives follows, and then notes on the ones that need them. The
codes are only there so that an option can be named elsewhere.

### 4.1 Drafts

> **The question:** does a draft survive a reload or a login?
>
> **In short:** not today. Signing in before the first edit is enough
> (D1). Keeping drafts in the browser's storage (D2) is a small extra
> that depends on nothing else and makes a failed submit harmless.

Pending changes are lost on a full page load. That matters because a
redirect to a login provider is a full page load, and so is a reload by
accident.

| | Option | Notes |
|---|---|---|
| D1 | Leave it | The edit switch only shows for someone signed in, so login comes before the first edit. A session that runs out mid-edit needs a login in another tab. |
| D2 | Keep the pending changes in `sessionStorage` or `localStorage` | Survives a reload and a redirect. A draft can then outlive a release, which the check reports as stale. |
| D3 | Drafts on the server | Needs identity and a store before anything else. |

### 4.2 Identity

> **The question:** how does someone sign in?
>
> **In short:** nobody signs in while it's only you (I0). GitHub when
> others are invited (I4). An invite link (I2) or WAYF (I5) as the second
> way in, for people without a GitHub account. A proxy (I3) is the choice
> if you'd rather configure a login than own its code.

| | Option | Code in DanNet | To run | Who can sign in | Strength |
|---|---|---|---|---|---|
| I0 | No login: development only, or an IP allowlist in Caddy | none | none | whoever is on the network | by network |
| I1 | Basic auth in Caddy on the editor's paths | none | passwords to hand out | whoever has a password | weak |
| I2 | A signed invite link | small | a signing key | whoever holds a link | weak |
| I3 | oauth2-proxy behind Caddy | none, a header is read | one more container and its secrets | GitHub or any OIDC provider | strong |
| I4 | Sign-in with GitHub in the service | small | a client secret | anyone with a GitHub account | strong |
| I5 | WAYF over OIDC | the same as I4 | a client secret and a sponsor statement | Danish institutions, others through eduGAIN | strong |
| I6 | WAYF over SAML | large | certificates and metadata | as I5 | strong |
| I7 | ORCID | the same as I4 | a client secret | anyone with an ORCID iD | strong |
| I8 | A link by mail | medium | outgoing mail | anyone with a mailbox | medium |

- **I2, the signed invite link.** The server signs a small value, e.g. a
  name, a role and an expiry date, and the link carries it. Opening the
  link sets the session cookie. It needs no provider, no registration and
  no account. A link can be passed on, which is acceptable for an editor
  and not for a curator.
- **I3, the proxy.** oauth2-proxy handles the whole login and can limit it
  to an organisation, a team, the collaborators of a repository or a list
  of users. Caddy asks it about each request with `forward_auth` and
  passes the user's name on in a header. DanNet then has no login code,
  and WAYF would be a change of configuration. The costs are a fourth
  container, and that the header is only trustworthy when the service
  can't be reached around Caddy, so port 3456 would have to be closed. It
  says who is allowed in, not who is an editor and who is a curator.
- **I4, I5 and I7 are one piece of code.** All three are the authorization
  code flow: redirect, receive a code, exchange it, read who it is. The
  provider is a map of three addresses, a client ID and a secret. So
  starting with GitHub doesn't close WAYF or ORCID. The service has no
  HTTP client dependency today, and the JDK's client is enough for this.
- **I4, GitHub.** A GitHub App can identify a user without asking for any
  permission. DanNet only needs the login, so the token can be thrown away
  at once. You can register the app yourself.
- **I5, WAYF over OIDC.** WAYF supports the code flow for services now, so
  pedestal-sp needn't be ported. The WAYF Secretariat issues the client ID
  and secret, and a connected institution, here KU, has to send a sponsor
  statement. WAYF releases a fixed set of claims that is agreed when the
  service is connected. What a foreign institution releases through
  eduGAIN is still worth testing early, as the plan says.
- **I6, WAYF over SAML.** Porting pedestal-sp from Pedestal 0.5 to 0.8 is
  the most code of any option. WAYF also describes a service called
  SAML2jwt that hands a service a signed token after a SAML login. I
  haven't read how it works.
- **I7, ORCID.** The public API is free for non-commercial use and allows
  sign-in. It suits researchers anywhere. A person's name on ORCID can be
  private, so the iD may be all that DanNet gets.

### 4.3 Roles

> **The question:** who is an editor, and who is a curator?
>
> **In short:** curators by their permission on the GitHub repository
> (R1), since they act on the repository anyway. Editors the same way
> among colleagues, and by a list (R2) or their invite (R4) once they are
> people who shouldn't manage the repository's issues.

An editor may see edit mode, run the check and submit. A curator may also
accept and reject.

| | Source of the role | Works with | Cost |
|---|---|---|---|
| R1 | The user's permission on the GitHub repository | GitHub sign-in | The lowest role that differs from the public is triage. |
| R2 | A list in a file in the repository | any provider | A list to keep, and a deploy or a fetch to pick up a change. |
| R3 | A team in the GitHub organisation | GitHub sign-in | Only members of the organisation can be in a team. |
| R4 | The signed invite itself | invite links | The role is fixed until the link expires. |
| R5 | Everyone signed in is an editor | any provider | Proposals are open, so the check has to be guarded. |

- **R1 in detail.** One API call returns a user's role on a repository. I
  tried it: you get every permission, and an account with no tie to the
  repository gets `read`, because the repository is public. So `read`
  can't mean "invited". Triage can, and it lets its holder label and close
  issues and pull requests, which is fine for colleagues and too much for
  strangers. Inviting someone is adding them on GitHub, with no list and
  no admin page in DanNet.
- **R2 in detail.** The list is versioned and changed by commit like
  everything else. Read from GitHub with a cache, a change needs no
  deploy.

**The session** is an encrypted cookie with the user's ID, name and role,
so the server stores nothing. The role is read at login and is as old as
the session. Pedestal 0.8 has a CSRF interceptor. The routes that write
only take EDN from the app, so checking the `Origin` header and the
content type on those routes is the lighter alternative.

### 4.4 How a page learns who is signed in

> **The question:** how does a cached page know who is signed in?
>
> **In short:** pages stay the same for everyone, and the app reads a
> second cookie (P2). It fits what is there: edit mode is already state
> in the app, and the app already reads a flag from the page to know
> that it runs in development.

Pages are cached for a day and look the same for everyone.

| | Option | Notes |
|---|---|---|
| P1 | The server renders the edit switch for a signed-in editor | The HTML then differs by login. The `Vary: Cookie` header keeps the copies apart, but a cached page can show the wrong state after a login or logout. |
| P2 | Pages stay the same, and the app reads a second, readable cookie with the name and the role | Nothing changes in rendering or caching. The cookie is only for display. The routes still check the real session. |

### 4.5 Where a proposal goes

> **The question:** where does a proposal go when it is submitted?
>
> **In short:** a file in your working tree now (S1), and a pull request
> that a bot makes in production (S4). S4 can be used on the day it
> works, with GitHub's own page for review, and a queue in DanNet can be
> put on top later. A plain commit to a `proposed` directory (S5) is its
> rival if review ends up in DanNet anyway.

Submitting in production is three things in one route: check the role, run
the check, and hand the text to a store. The store is the open part.

| | Store | State on the server | Secrets in production | Editor needs GitHub | Review happens |
|---|---|---|---|---|---|
| S1 | A file in the working tree, in development | none | none | no | in your own diff |
| S2 | A link to a pre-filled GitHub issue | none | none | yes | on the issue |
| S3 | A link to a pre-filled new file on GitHub | none | none | yes | on a pull request |
| S4 | A pull request that a bot makes | none | the app's key | no | on the pull request, or in DanNet on top of it |
| S5 | A bot commit to a `proposed` directory | none | the app's key | no | in DanNet only |
| S6 | A git repository on the volume | a repository | a push key, if mirrored | no | in DanNet only |
| S7 | Files on the volume | files | none | no | in DanNet only |
| S8 | SQLite or another small database | a database | none | no | in DanNet only |
| S9 | A named graph for each proposal in TDB2 | the live database | none | no | in DanNet only |
| S10 | An issue that a bot makes | none | the app's key | no | on the issue |
| S11 | Mail, or a download | none | mail settings | no | by mail |

- **S1** makes the editor produce real change files today. Section 6
  starts with it.
- **S2** rests on a documented feature: a link can fill in the title,
  body and labels of a new issue. A link that is too long gets a 414
  error, so it only carries small proposals. A curator then copies the
  text into a file, or an Action does so when the issue gets a label.
  That Action is code in a second place, and the issue's body becomes a
  data format.
- **S3** is the same idea for a new file, where GitHub forks and opens a
  pull request for someone without write access. GitHub documents the
  `filename` parameter, but not `value`, which GitLab and Gitea describe
  as copied from GitHub. I couldn't try it without a GitHub sign-in. The
  pull request comes from the user, so it can touch any file.
- **S4** is three API calls: make a branch, put the file on it, open the
  pull request. The proposer is the commit's author, and the bot is the
  committer. The server needs no git and keeps nothing. By construction
  the pull request holds one file in `resources/changes/`, which the
  accepting side can verify. Two consequences of the bot being the pull
  request's author: the proposer has to be mentioned in the text to get
  GitHub's mails, and nothing on GitHub stops a curator from approving
  their own proposal.
- **S5** drops branches and pull requests. A proposal is a file in
  `proposed/`, and accepting moves it to `accepted/`. The status is still
  where the file is. It is fewer concepts than S4, but discussion, mails
  and a review page all have to be built in DanNet before the first
  proposal can be reviewed.
- **S6 and S7** give the server data to look after. Backup, history and
  the way to the build machine become DanNet's job, and today that way is
  SFTP by hand.
- **S8** buys queries that this volume doesn't need.
- **S9** breaks an earlier decision: the live database would no longer be
  read-only, and its caches assume that it is.
- **S10** needs no branch, but the status becomes a label that has to be
  kept in step, and the build would have to read issue bodies.

### 4.6 Which repository

> **The question:** which repository holds the proposals, and who merges?
>
> **In short:** the code repository while you're the only curator (Q1).
> With the first curator who isn't a developer, either a repository of
> its own (Q2) or a bot that merges (Q4). Moving the files later is
> cheap, and proposals in flight are the only cost.

| | Option | Notes |
|---|---|---|
| Q1 | The code repository, `resources/changes/` | As today. A curator who merges on GitHub has write access to the code too. |
| Q2 | A repository of its own for change files | Curators write to data only, and the code's history stays free of proposals. The build takes it as a git dependency pinned by commit, as Theophrastus is, so `io/resource` keeps working and a release names its exact set of changes. One more repository, and a pin to move at release. |
| Q3 | The code repository with branch protection and code owners | The rules live in GitHub's settings. A curator still needs write access to merge. |
| Q4 | The code repository, and the bot merges | A curator needs no write access. The accept button in DanNet checks the role and merges with the app's token. GitHub's own merge button isn't available to them, so the button in DanNet (V3) has to exist from the start. |

The store should take the repository as a parameter either way, so that a
sandbox repository can be used for trying the flow.

### 4.7 Review

> **The question:** where does a curator look at a proposal and decide?
>
> **In short:** no review while you're the only one (V0). GitHub's page
> with a preview on DanNet when others propose (V1 and V2). A queue in
> DanNet when a curator doesn't want to use GitHub (V3).

A curator needs to see what changes in context, the check's result, who
proposes it and why. They need to discuss it, and to accept or reject it.

| | Option | Notes |
|---|---|---|
| V0 | None | A curator's own changes go straight in. |
| V1 | GitHub's pull request page | The server writes the text: the resources touched, with links, the check's result, the proposer and a link to the preview. Merging accepts, closing rejects. No review code, but the diff is EDN. |
| V2 | V1 and a preview on DanNet | The changes page, read-only, reads the file of a proposal and runs the check live. The page already draws from `:retract` and `:add`. A blank node that a file finds with `:where` needs new work. |
| V3 | A queue in DanNet on top of the pull requests | It lists the open ones and has accept and reject buttons, which call the API. Curators never see GitHub. |
| V4 | A queue of DanNet's own | The same screen over S5, S6 or S7, with the status changes as DanNet's code. |

- **Revising a proposal.** A curator can edit the file on the branch in
  GitHub's editor for a small fix. A proposer can withdraw and send again,
  which D2 makes painless. Loading a file back into the editor as pending
  changes is the inverse of what submitting does to blank nodes, and it is
  new work that can wait.
- **Accepting a part.** One submit is one file and is accepted whole. The
  editor already gathers what belongs together into one change, so a later
  button that submits one resource alone would give smaller proposals.
- **A second pair of eyes** is a policy at first. With V3 or Q4, the
  accept button could refuse a curator's own proposal.
- **Mails** come from GitHub for people with accounts. Someone who signs
  in another way gets none, and needs a page that lists their proposals.

### 4.8 The check

> **The question:** when does the check run, and against which data?
>
> **In short:** at submit, live on the preview, and again in the build.
> It runs against the last release, so a proposal can collide with a
> change that is accepted but not released yet. That gap can be lived
> with at first (B1).

The check exists (`shapes/validate-changes`). The open parts are when it
runs, what it is recorded as, and what it runs against.

**When and where**

| | Option | Notes |
|---|---|---|
| C1 | At submit, on the server | The build stops on a violation anyway, so a submit with one could be refused. See decision 6. |
| C2 | Recorded: in the pull request's text, or as a commit status | A status is readable by GitHub, which can then block a merge. That needs branch protection. |
| C3 | Live on the preview | Always against the database as it is now. |
| C4 | In CI | CI has no database. It would build one, at four to nine minutes and 8 GB, or call DanNet's check route. |
| C5 | In the release build | Exists, and has the last word. |

C1, the text of C2, C3 and C5 are enough. C4 can wait until a pull request
arrives that DanNet didn't make.

**What it runs against.** The live database is the last release. Changes
that are accepted since then are files on `master` and aren't in it. So a
proposal that changes a value which an accepted change already changed
passes at submit and fails in the build. The editor also still shows the
old value.

| | Option | Notes |
|---|---|---|
| B1 | Accept the gap | The failure is loud and goes back to a curator. Rare with few editors. |
| B2 | The check makes the accepted changes first | The server reads the accepted files from `master` and checks them together with the proposal. Each check gets slower as a release fills up. The editor still shows old values, but the check says so at once. |
| B3 | Editing happens on a site built from `master` | Its database has the accepted changes, so the gap is gone and the pages show them. It needs a second site (E5). |
| B4 | The site reads from the release with the accepted changes on top | The gap is gone on the one site, with no build. Scenario 5.5 describes it. |

B1 first. B2 when the first stale proposal has cost someone time, unless
B4 is built by then, which makes B2 and B3 unnecessary.

**Cost.** The check has to sit behind the editor role, with one check at a
time for each user and a time limit. I saw no size limit on the body in
the check's interceptor.

### 4.9 Accepting

> **The question:** in what order are accepted changes made, and how does
> a new entry get its ID?
>
> **In short:** in the order of the file names (O1). IDs made in the
> browser (N3), which removes temporary IDs. What an ID looks like is
> yours to decide.

**Order**

| | Option | Notes |
|---|---|---|
| O1 | By file name, i.e. by the time of submission | The build only needs the tree. A proposal accepted late can land before one accepted early. |
| O2 | A sequence number given at acceptance | Accepting is then a rename, not a plain merge. |
| O3 | A list of the files in order | Every acceptance edits the same file, so two at once conflict. |
| O4 | The order of the merges in git's history | The build would need the history, and the Docker build only copies the tree. |
| O5 | GitHub's merge queue | Available for public repositories of an organisation. It only helps with a check in CI. |

O1. Two accepted changes to one value are the only real conflict. "Match
exactly once" already makes that fail loudly, and a curator then edits or
reverts one of them. Taking an accepted change back before a release is a
revert of its commit.

**IDs of new entries.** A published ID is permanent. Today a new entry has
a temporary ID such as `dn:new-synset-1`, and the build refuses it.

| | Option | Notes |
|---|---|---|
| N1 | A counter in a file | Every acceptance edits that file, so two at once conflict, and accepting has to be code. |
| N2 | The pull request number as the counter | Unique, permanent and free. It is only known once the pull request exists, so the file is rewritten afterwards, and the IDs are tied to the store. A file written in development (S1) has no number. |
| N3 | Made in the browser, random or from the time | No ID is ever temporary. The `temporary?` check, the rewrite at acceptance and the build's refusal all go away. A collision is unlikely and shows as changes that don't match. The IDs won't look like DDO numbers. |
| N4 | Given by the build at release | An entry has no lasting address between acceptance and release, and temporary IDs would have to be unique across files, which they aren't. |
| N5 | Derived from the content | Changes when the entry is edited before acceptance. |

N3 takes a concept out of the system, and it is the only option that
doesn't depend on the store. N2 gives the neatest IDs if S4 is certain.
Names are yours to decide (decision 4).

### 4.10 Releases

> **The question:** how do accepted changes get into a release, and how
> soon does anyone see them?
>
> **In short:** the build reads the whole directory, and shipped files
> are kept in a directory named after their release (L2). Releases stay
> by hand for now (E1) and then become one command (E2).

**Reading the changes.** The build can list the directory, sorted, where
`release-changes` now names two files. A merge then schedules a change,
and a release correction is a new file.

**After a release** the files have to go, or the next build makes the
changes twice and stops.

| | Option | Notes |
|---|---|---|
| L1 | Delete them | As step 10 says today. The history and the tag keep them. |
| L2 | Move them to a directory named after the release | The shipped set stays readable in the tree. |

L1 leaves the least in the tree. L2 costs nothing and keeps scenario 5.9
open, where every entity page has a history, so L2 is my pick.

A release also moves the base of every open proposal. The preview's live
check (C3) shows which ones went stale.

**Cadence and automation**

| | Option | Notes |
|---|---|---|
| E1 | By hand, when you decide | Today. Editors wait weeks or months to see their work. |
| E2 | One command for the ten steps | Build, exports, compaction, zip and the GitHub release with its assets, run on your machine. Useful whatever else is chosen. |
| E3 | The same command in GitHub Actions, on a tag | Release notes can be generated from the merged pull requests. A free runner has 16 GB of memory and a 14 GB disk. One release database was 16.9 GB before compaction, so a build may not fit. A runner of your own or a paid larger one is the fallback. |
| E4 | Production fetches the database from the release | Replaces SFTP. A release asset has to be under 2 GiB, and I don't know what the 4.4 GB database is when zipped. |
| E5 | A second site built from `master` | Accepted changes show within a day, and editing there closes the gap of section 4.8. It needs E3 first, and a second machine, since production has 3.6 GiB of memory. |
| E6 | Production itself is rebuilt from `master` on a schedule | The site and the dated downloads drift apart. |
| E7 | Writes to the live database | Rejected in the plan. |
| E8 | The accepted changes laid on top of the release in memory | Visible in minutes with no build and no second machine. The stored database stays read-only. Scenario 5.5. |

E1 now, with the build reading the directory. E2 next, and E3 when
releases become frequent. If the wait hurts editors, E8 is cheaper than
E5.

### 4.11 Feedback

> **The question:** how does a proposer hear what happened?
>
> **In short:** through GitHub's mails. People without an account need a
> page in DanNet.

- **To the proposer:** GitHub's mails when they're mentioned, and a link
  to GitHub's own list filtered to them, which needs no code. People
  without an account need a page in DanNet.
- **To readers:** a marker on an entity page that a change is scheduled.
  The accepted files are in the jar at deploy, so the marker is as fresh
  as the last deploy unless they are fetched.
- **To curators:** GitHub's notifications, and later the queue's count.

## 5. Scenarios

Section 4 took the steps one at a time. This section puts them together
and follows a change through fifteen whole scenarios.

- **Scenarios 1 to 4** differ in where the write side lives.
- **Scenarios 5 to 7** change when an accepted change becomes visible.
- **Scenarios 8 to 10** change what the source of truth is.
- **Scenarios 11 and 12** change who makes changes and who decides.
- **Scenarios 13 and 14** change what an identity is.
- **Scenario 15** hands the job to someone else's platform.

They aren't exclusive. Each one ends with what is worth taking from it
even if the scenario itself isn't chosen, and section 5.17 says how they
combine.

### 5.1 No write side: a file or a link

**The idea.** The editor only makes change files, and a person moves them.

**How it goes**

1. You edit in the editor on your own machine and submit.
2. The server writes the file into `resources/changes/` (S1).
3. You read the diff, commit and push. The next build has the change.
4. For someone else, the editor is open on wordnet.dk behind an invite
   link (I2). Submitting opens a pre-filled GitHub issue (S2) or
   downloads the file, and you put it in the directory.

**What it needs.** The build reading the directory, and one route that
writes a file.

**What goes away.** Sessions, secrets and stores.

**What it costs.** You are the transport, and nothing tracks a status. A
link only carries a small proposal.

**Worth taking.** All of it. Every other scenario starts here.

### 5.2 Pull requests that a bot makes

**The idea.** GitHub is the write side, and the DanNet server stays
without data.

**How it goes**

1. An invited editor signs in with GitHub. Nothing is asked of their
   account but who they are.
2. They edit, run the check and submit.
3. The server checks their role and runs the check. It makes a branch,
   puts the file on it with the editor as author, and opens a pull
   request.
4. The text of the pull request lists the resources with links, gives the
   check's result, mentions the editor and links to a preview on DanNet.
5. A curator gets GitHub's mail and opens the preview, which is the
   changes page fed from the file with the check run live. They discuss on
   GitHub and merge or close.
6. A merged file is in the next release. The editor gets a mail at the
   merge and finds the change in the release notes, which GitHub can
   generate from the merged pull requests.

**What it needs.** A GitHub App, a login, three API calls and the preview
route. Production gets three secrets.

**What goes away.** A store and its backup, a status field, mails and a
page for managing roles.

**What it costs.** Proposals are public. Curators read EDN until there is
a queue in DanNet (V3). The submit dialog has to carry the licence
agreement. Everything depends on GitHub being there.

**Worth taking.** The status as the place of a file, and the role as a
permission that GitHub already keeps.

### 5.3 Issues and an Action

**The idea.** The same outcome with nothing secret in production. GitHub's
own machinery does the writing.

**How it goes**

1. An editor uses edit mode on wordnet.dk, behind an invite link.
2. Submitting opens a new GitHub issue with the title, the label and the
   change file as its text already filled in. The editor presses GitHub's
   own button, signed in to GitHub.
3. An Action reacts to the new issue. It sends the text to DanNet's check
   route and comments with the result and a preview link.
4. A curator adds the label "accepted". The Action writes the file to the
   change directory with the issue's author as the commit's author, and
   closes the issue.

**What it needs.** A workflow file and a small script. Babashka can read
the text with the same reader as the build. The check route has to answer
GitHub's runners.

**What goes away.** Login code and every secret in production.

**What it costs.** A link that is too long gets a 414 error, so large
proposals are pasted by hand. The editor can change the text before
sending it. The status is a label, which can drift. The logic lives in a
second place and partly in YAML.

**Worth taking.** The pre-filled issue link, as a "report a problem" link
on every entity page (see 5.11).

### 5.4 DanNet's own write side

**The idea.** The plan as it is written. Everything is DanNet's own.

**How it goes**

1. A researcher signs in through WAYF with their university account.
2. They edit and submit. The server stores the file on its volume, with
   who and when beside it.
3. A curator, known from a role list, opens a queue page in DanNet. It
   lists the proposals, shows each as a preview, and has accept and
   reject buttons with a note.
4. The proposer gets a mail through KU's mail server.
5. At a release, the accepted files are moved from production to the
   machine that builds.

**What it needs.** The WAYF connection with KU's sponsor statement, the
login, sessions and CSRF protection, a store, a backup job, the queue
with its status changes, outgoing mail, and a role list with a way to
change it.

**What goes away.** The dependence on GitHub, public proposals, and
accounts anywhere but at the researcher's own institution.

**What it costs.** It is the most to build and to run. The server holds
data that mustn't be lost, and that data needs a path to the build
machine.

**Worth taking.** The queue page. It is the same screen as V3 in scenario
2, so building it there loses nothing.

### 5.5 The release with the accepted changes on top

**The idea.** The database that a page is read from is a value: the
release, with a list of changes made on top of it in memory. Datomic calls
this `with`. A change shows on the site minutes after it is accepted, and
nothing is built.

**This already exists in the code.** The check's function,
`validate-changes`, lays a Jena `Delta` graph over the stored `dn:` graph,
makes the changes on the delta and reads the union. That is how the check
sees the data as the changes would leave it, without writing.

**What I measured** on 1 December 2026, in the running development
server, read-only, with one added value on `dn:synset-3047`:

| Step | Time |
|---|---|
| Laying a delta over the `dn:` graph and making a dataset of it | 155 ms |
| Making an inference database over that dataset | 21 ms, plus 121 ms for the schemas |
| The first read of the synset through inference | 140 ms |
| The second read | 1 ms |
| The same read from the live database, warm | 5 ms |
| The largest synset, `dn:synset-43760`, cold | 96 ms, against 54 ms live |

Both entities were identical to the live ones apart from the added value.
Jena builds the inference lazily, which is why the layered database costs
so little to make.

**How it goes**

1. At start, and whenever `master` changes, the server reads the accepted
   change files and makes the value "release with accepted changes". It
   builds its caches for that value in the background and then swaps one
   reference.
2. Pages, search and SPARQL read from that value. An accepted change is on
   the site within minutes.
3. The editor shows what is accepted, and the check runs on the same
   value. The gap of section 4.8 is gone.
4. A preview of a proposal is one more layer. Any page can be opened as
   proposal 123 would leave it, so a curator browses the site in that
   state and doesn't read a list of triples.
5. A release folds the layer into the stored database, as a build does
   today. The layer is then empty again.

**What it needs**

- A dataset that opens the stored database's read transaction itself. My
  experiment ran inside one outer transaction.
- The caches that are built at start, made again for each new value: the
  search index (about 11 seconds), the hypernym graph, the synset
  relations and the entity cache.
- The derived values for the layer, which the check already makes for the
  resources that a change touches.
- A page's cache key that includes the layer, as the stylesheet's hash is
  part of its address.
- A line on the site that says what it shows, e.g. the release of
  2 October 2026 with 14 accepted changes.

**What goes away.** The gap between the release and what is accepted, the
second site (E5), a marker for scheduled changes, most stale proposals,
and a separate preview: it is the same code with one more layer.

**What it costs.** The stored database stays read-only, but what the site
shows now changes between releases, which softens a decision of the plan.
The site and the downloads differ until the next release. Each open
preview holds memory, so previews need a small bound. Unknown: the speed
with thousands of changes in the layer, a removal with ten thousand
references, and the memory of a second inference model on a machine with
3.6 GiB.

**Worth taking.** A proposal as a layer for curators, since the check
already makes that value. And the habit that "the database" in the
service is one value behind one reference.

### 5.6 Every merge is a release

**The idea.** Nothing waits. The `master` branch is the dataset, a build
runs for each merge or each night, and the site switches to it. Dated
releases become tags.

**How it goes**

1. A merge starts a build on a runner. The build validates, exports and
   compacts.
2. The database goes to the server. The service opens the new directory
   and drops the old one. Database names are already hashes of their
   inputs, and `reset-db!` already swaps one database for another.
3. Once a month a tag makes the formal release with its assets. Zenodo's
   GitHub integration can archive each tagged release and give it a DOI,
   with one more DOI for all versions together.

**What it needs.** A runner with the disk and memory for a build, which
probably means one of your own. A transfer of 4.4 GB for each build, or a
build machine beside production. A check before each merge (C4), since a
broken build now blocks everyone, and that is where GitHub's merge queue
earns its place.

**What goes away.** The wait, and the gap of section 4.8.

**What it costs.** It is the heaviest in infrastructure. Scenario 5 gives
the same visibility without any, while this one gives the fully built and
validated dataset each time. They combine: scenario 5 between builds and
a build each night.

**Worth taking.** The release as one command (E2), DOIs for releases, and
the build's identity shown on the site.

### 5.7 Edit first, review after

**The idea.** A trusted editor's change is accepted when it passes the
check. Curators look at what went in and take back what is wrong, as the
recent changes of a wiki are patrolled.

**How it goes**

1. A trusted editor submits. The check passes, and the bot commits the
   file to `master`.
2. With scenario 5, the change is on the site in minutes.
3. Curators have a page of recent changes, which is the git log of the
   change directory. A button there reverts a change by removing its file.
4. Everyone else's proposals still wait for review.

**What it needs.** Scenario 5, since nothing would show earlier without
it. A role for trusted editors, with a strong login. The page of recent
changes.

**What goes away.** The queue as a bottleneck, and the wait for one's own
fix.

**What it costs.** Wrong data can be on the site for a while, though not
in a release unless nobody looks. A revert can leave later changes stale.

**Worth taking.** The page of recent changes. It is a view of the git
log, it stores nothing, and it is useful in every scenario.

### 5.8 The dataset is text in git

**The idea.** The `dn:` graph lives in a repository as sorted text. A
change is an ordinary diff, and the database is built from the files.
Open English WordNet works this way, with YAML files.

**The size of it.** I counted the `dn:` graph: 2,200,295 triples, 210,013
named subjects and 133,395 blank nodes as subjects. The Turtle file of the
last release is 131.6 MB.

**How it goes**

1. The graph is written once as text, one triple to a line, sorted, in
   some hundreds of files by kind of resource and range of ID.
2. A blank node keeps the label it has in its file. Labels are stable
   because the files are edited and never written out again from a
   database.
3. The editor's change becomes removed and added lines, which is what
   `:retract` and `:add` are. The bot commits them, in several files at
   once if needed.
4. Review is a line diff. Two changes to one line conflict in git, which
   is "match exactly once" for free.
5. Git's log and blame give the history and the author of every triple.
6. A release is a tag, and the build loads the files.

**What it needs.** A canonical writer and a first export. A build that
starts from the files and not from the assets of the last release, which
changes the bootstrap at its root. The derived values kept out of the
files, so that they don't fill every diff. A repository for 130 MB of
text, which means one of its own.

**What goes away.** The change format with its `:where` patterns, since a
blank node has a name in the text. Change files and clearing them. The
code that finds stale changes, since git does that.

**What it costs.** It is the largest migration of all. 133,395 blank nodes
get labels that have to mean something for good. The corrections that are
Clojure code in a release today become scripts that rewrite files. It
reverses the decisions that a change is data and that the format is
DanNet's own. Quit Store is the nearest existing tool, and it would
replace Jena.

**Worth taking.** A sorted export with one triple to a line, published
with each release, so that anyone can diff two releases. And the
observation that names for blank nodes would make `:where` unnecessary.

### 5.9 The log is the product

**The idea.** No change file is ever deleted. DanNet at a release is the
release before it with a list of changes made, and that list is published
and shown.

**How it goes**

1. After a release, its files move to a directory named after it (L2).
2. Every entity page gets a history: the changes that touched the
   resource, each with who, when and why, across releases.
3. Release notes come from the same files.
4. A release credits its contributors by name, with an ORCID iD where
   they have one, so that an invited researcher has something to cite.
5. The log ships with the release, as the EDN files or as RDF with
   PROV-O. Someone who keeps a copy of DanNet can then update it change
   by change and see where a triple came from.

**What it needs.** The files kept. An index from a resource to its
changes, made at build time. A view of a resource's history, which can
reuse how the changes page draws a change. A field for the reason in the
submit dialog.

**What goes away.** Step 10's clearing of files. The question of who
changed something and why, which the page then answers.

**What it costs.** The log starts now. Earlier history is in Clojure code
and release notes. Names stay in a public log for good.

**Worth taking.** Keeping the files costs nothing today and keeps this
open. That is why L2 is my pick for decision 7.

### 5.10 Layers from others

**The idea.** A set of change files on top of a release is something that
can be published: an extension. A research group keeps its own layer in
its own repository, e.g. a domain vocabulary or relations that are still
contested, and DanNet can show it or take it in.

**How it goes**

1. A layer is a directory of change files with a small description: a
   name, a licence and the release it is made for.
2. DanNet keeps a list of the layers it knows. A page can be opened with
   one of them on top, through the machinery of scenario 5.
3. Taking a layer in is a pull request with its files.
4. At each release, a layer's owner runs the check to see what went
   stale.

**What it needs.** Scenario 5. A list of known layers, since a page
mustn't load changes from any address. IDs for new entries that can't
collide across layers, which is one more argument for IDs that need no
counter (N3).

**What goes away.** The choice between "in DanNet" and "not in DanNet".
Experimental data has a place.

**What it costs.** Support for other people's layers, and their work at
every release.

**Worth taking.** The check as a public service: a route and a command
that say whether a change file still fits the current release. It helps
anyone who derives data from DanNet.

### 5.11 Makers besides the editor

**The idea.** The editor is one way to make a change file. Everything
after the file is shared, so other makers cost little.

**Agents.** The MCP server gets a tool that proposes a change through the
same store, under its own identity and with a label that says a machine
made it. An agent could work through the irregularity queues, e.g. the
382 synsets with several ILIs, and propose a fix with a reason for each.
Curators review them in the same place, and nothing a machine made is
accepted without a person.

**Tables.** Lexicographers often prefer a sheet, and data has come into
DanNet from spreadsheets before. A converter turns rows into a change
file through the editor's templates, which are data already. The file
then gets the same preview and check.

**Problem reports.** Every entity page gets a link that opens a
pre-filled GitHub issue with the resource's ID and label. It is no
change, only a pointer, and a curator or an agent turns it into one. It
is open to everyone at no risk, it needs no server code, and it rests on
a documented GitHub feature.

**What it needs.** The preview of any change file, and the store as one
function. The problem report needs nothing.

**What it costs.** A review load that can grow faster than the curators,
so a machine's proposals need a cap.

**Worth taking.** The problem report link can go on the production site
today.

### 5.12 Curation by exception

**The idea.** Most changes don't need a person, and rules say which do.

**How it goes**

1. A proposal is classed from its own content: the properties it touches,
   whether it removes anything, whether it makes new entries, the check's
   warnings, and the proposer's role.
2. The classes are data in the editor's rules. A spelling fix in a
   definition by a trusted editor is accepted when the check passes. A
   new relation waits for a curator. The removal of a synset waits for
   two.
3. Curators see the rest, and a digest of what went in by itself.

**What it needs.** The check recorded as a status with branch protection
(C2), or the bot merging. The classes, and someone who owns them.

**What goes away.** Most of the queue.

**What it costs.** Rules to maintain, and a wrong class now and then.

**Worth taking.** Showing the class on every proposal even when all
review is by hand, e.g. "touches a definition" or "removes 3 references".
It is computed from the change alone, as the removal wizard's figures
are.

### 5.13 An editor is a key

**The idea.** Editors have no account anywhere. The browser makes a key
pair whose private half can't be read out, a curator adds the public half
to a list in the repository, and each submission is signed.

**How it goes**

1. On a first visit, "ask for access" shows a short code, the
   fingerprint of the browser's new key.
2. The researcher sends the code to a curator, who adds it to the list
   with a name and a role. That is a commit.
3. From then on, the browser signs what it submits. The server checks the
   signature against the list and hands the text to the store.

**What it needs.** About fifty lines on each side, with the JDK's own
signature classes on the server. A time or a number in the signed text,
so that a submission can't be sent twice. The check route guarded the
same way.

**What goes away.** The login flow, sessions, cookies, CSRF protection
and the registration with a provider. A signature isn't sent by the
browser on its own, so a forged request from another site has nothing to
ride on.

**What it costs.** A key belongs to one browser. A new laptop, or cleared
site data, means asking again. Onboarding is by hand, which is fine for
tens of people. Passkeys are the standard form of the idea and move
between a person's devices, but checking them takes a library and state
on the server.

**Worth taking.** A signature ties a proposal to its author whatever
carries it, a mail and an issue included. It is the strongest light
option for editors, beside the invite link (I2).

### 5.14 The browser talks to GitHub itself

**The idea.** The server never gets a route that writes. The app in the
browser holds the user's GitHub token and makes the fork, the commit and
the pull request.

**How it goes**

1. The editor signs in from the app, with the code flow and PKCE.
2. The app calls GitHub's API directly: fork, commit, pull request.
3. The check is still asked of DanNet, which only reads.

**What it needs.** GitHub announced PKCE in July 2025. A maintainer said
at the time that the token endpoint still couldn't be called from a
browser, and I found no word that this has changed. Until it has, a small
relay on the server makes the exchange.

**What goes away.** Sessions, cookies, the store route and the app's key.

**What it costs.** A token that can write to the user's repositories sits
in the browser. Every editor has a fork, and a pull request from a fork
can touch any file.

**Worth taking.** Little beyond the link of scenario 1. It is here so
that the idea is on record.

### 5.15 Someone else's platform

**The idea.** Wikibase already has editing, history, discussion,
watchlists and patrolling.

**Wikidata itself** holds Danish lexemes with senses. Its content has to
be CC0, and DanNet is CC BY-SA, so DanNet's data can't go there.

**A Wikibase of your own** gives freedom in the model. Synsets and their
relations would have to be mapped onto its items, lexemes and senses, and
back at every release. That round trip is why VocBench was set aside in
the plan, and the shapes couldn't check an edit as it is made. I couldn't
confirm the licence terms of Wikibase Cloud.

**Worth taking.** Its feature list, as a picture of what a community of
editors ends up wanting: a history for each entry, a place to discuss
one, a watchlist, recent changes, a mark for what is patrolled, and undo.
Scenarios 7 and 9 give several of them from the git log.

### 5.16 Side by side

| | Scenario | To build | To run | An accepted change shows | Against the plan |
|---|---|---|---|---|---|
| 1 | A file or a link | small | nothing | at the next release | no |
| 2 | Pull requests by a bot | medium | three secrets | at the next release | WAYF, GitHub accounts |
| 3 | Issues and an Action | small, in two places | nothing in production | at the next release | GitHub accounts |
| 4 | DanNet's own write side | large | a store, backups, mail, WAYF | at the next release | no |
| 5 | The release with changes on top | medium, with unknowns | more memory | in minutes | softens "read-only" |
| 6 | Every merge is a release | large | a build machine | within the hour | the release cycle |
| 7 | Edit first, review after | small, on top of 5 | a trust list | in minutes, before review | curation |
| 8 | The dataset is text in git | very large | a data repository | at the next build | the change format, the bootstrap |
| 9 | The log is the product | small | nothing | as before | no |
| 10 | Layers from others | medium, on top of 5 | a list of layers | as before | no |
| 11 | Other makers | small each | a bot's identity | as before | no |
| 12 | Curation by exception | medium | rules to own | as before | curation |
| 13 | An editor is a key | small | a list of keys | as before | WAYF |
| 14 | The browser talks to GitHub | small | perhaps a relay | as before | GitHub accounts |
| 15 | Wikibase | very large | another system | at once | most of it |

### 5.17 How they combine

- **The base is scenario 1, then scenario 2.** The change file and its
  directory are the same in scenarios 1 to 4, so starting there doesn't
  rule out scenario 4.
- **Scenario 5 is the radical one I'd look at next.** Its core exists in
  the check, the measurement is good, and it replaces three other things:
  the second site, the fix for the gap in section 4.8, and a separate
  preview. A proposal as a layer for curators is the small first step.
- **Scenario 9 only asks that the files are kept,** which is a choice to
  make at the first release after the build reads the directory.
- **The problem report of scenario 11** is independent of everything and
  could be on the site this week.
- **Scenario 13 is the most interesting second way in** for editors
  without a GitHub account.
- **Scenarios 6, 7 and 12** are for a larger community than DanNet has
  now. Each is an addition on top of 2 and 5, so they stay open.
- **Scenarios 8 and 15 are different projects.** Scenario 14 has no
  advantage over the others.

Three small experiments would settle most of what is unknown:

1. Serve one page from a layered database outside an outer transaction.
2. Time a layer with a thousand changes, and one with a large removal.
3. Put a problem report link on one entity page.

## 6. Pieces that work alone

These are the parts of the work that can each be built and used alone.
The numbers are names. An order comes after the table.

| | Piece | Useful alone | Reused later | Needs |
|---|---|---|---|---|
| 1 | The build reads the whole directory | A release correction is a new file. | Every store ends there. | nothing |
| 2 | Submit writes a file, in development | The editor makes real changes for the next release. | The same route with another store. | nothing |
| 3 | Preview of a change file | Look at any change file before a build, with the check. | The link in a pull request, the queue, review of files that no person made. | nothing |
| 4 | Login and role | Invited people try the editor and the check in production. | The gate for submit and accept, other guarded pages, a second provider. | decisions 1 and 8 |
| 5 | The GitHub store | From your machine with your own token, submit opens a pull request. | Production with the app's token, lists of proposals, accepted files for the check. | decisions 2 and 3 for production |
| 6 | IDs made in the browser | Temporary IDs go away. | Independent of the store. | decision 4 |
| 7 | The release in Actions | Releases without your machine. | The second site. | piece 9 |
| 8 | Drafts survive a reload | No lost work. | A failed submit or a late login is harmless. | nothing |
| 9 | The release as one command | The ten steps become one. | Piece 7 runs it. | nothing |
| 10 | A problem report link on entity pages | Anyone can point at a mistake, today. | A source of work for curators and agents. | nothing |
| 11 | A proposal as a layer on any page | A curator browses the site as a change file would leave it. | The whole of scenario 5.5. | piece 3 |
| 12 | The shipped change files are kept | Old releases can be read in the tree. | A history on every entity page (5.9). | decision 7 |

- Pieces 1, 2, 3, 8, 9 and 10 need no decision and nothing else.
- Pieces 4 and 5 don't need each other.
- Submitting in production is pieces 2, 4 and 5 joined in one route.
- The accept button (V3), the second provider and the check on top of
  accepted changes (B2) are later additions to pieces 3, 4 and 5.

**An order:** 1 and 2 together, then 3. Piece 10 whenever you like, since
it needs nothing. Then 9, since it pays off at the next release whatever
happens to the editor. Then 4 and 5 when someone is to be invited. Piece
11 is the first step towards scenario 5.5, and it builds on piece 3.

## 7. What cuts across

These points apply whichever scenario is chosen.

### Security

- **Reading untrusted EDN.** The check reads with `clojure.edn` and two
  tag readers, which runs no code. A size limit on the body is missing.
- **The check as a way to use up the CPU.** Guard it with the role, one
  check at a time for each user, and a time limit.
- **File names** are made by the server and never taken from the request.
- **The text of a pull request** is written from data that a user typed,
  so labels and reasons have to be escaped, and only the proposer is
  mentioned.
- **The app's permissions** are "Contents" and "Pull requests" on one
  repository. Its key, the client secret and the cookie key are
  production's first secrets, passed in through the environment.
- **The login flow** needs the `state` parameter and PKCE, and the session
  cookie has to be `HttpOnly`, `Secure` and `SameSite=Lax`.
- **A pull request that DanNet didn't make** can touch any file, so the
  accept button should verify that a proposal is one file in the change
  directory.

### Privacy

With S4, proposals and their proposers are public, and git's history is
permanent. A GitHub user's commits can carry their login and GitHub's
no-reply address instead of a mail address. Someone who signs in another
way needs a display name that they choose, and has to be told at sign-in
that it becomes public. What KU requires here is for you to find out. This
isn't legal advice.

### Licence of contributions

The data is under CC BY-SA 4.0, and the repository's `LICENSE` is MIT.
GitHub's terms say that content added to a repository with a licence
notice comes under that licence. Two gaps follow:

- The notice that covers the change directory should say CC BY-SA, e.g. in
  a README there.
- With S4 the bot adds the content, not the proposer. So the agreement has
  to be in the submit dialog.

### Depending on GitHub

- The data is EDN files in git, which any host takes.
- Roles from R1 and the pull requests are GitHub's own. Gitea and Forgejo
  have similar APIs, and the store is one function.
- When GitHub is down, a submit fails. With D2 the draft is still there.

### Testing

The store is the seam. Tests run the route against the file store, and a
sandbox repository takes the real calls. The plan already postpones tests
of the routes to phase 3.

### Operations

Scenario 2 adds three secrets and nothing to back up. Scenario 4 adds a
store that has to be backed up and restored. Scenario 5 adds memory use
that has to be watched on a machine with 3.6 GiB.

## 8. What the picks reverse in the plan

The nine decisions are in the overview. Where each is argued:

| Decision | Options | Section |
|---|---|---|
| 1, a GitHub account for editors | I4 against I2, I5 and I7 | 4.2 |
| 2, public proposals | S4 | 4.5 and 7 |
| 3, the repository | Q1, Q2 or Q4 | 4.6 |
| 4, new IDs | N2 or N3 | 4.9 |
| 5, where review happens | V1 or V3 | 4.7 |
| 6, a broken rule at submit | C1 | 4.8 |
| 7, shipped files | L1 or L2 | 4.10 and 5.9 |
| 8, the second way in | I2, I5, I7 or scenario 13 | 4.2 and 5.13 |
| 9, accepted changes before a release | scenario 5 | 5.5 and 5.17 |

Choosing scenario 2 reverses three lines of the plan:

- "Login goes through WAYF."
- "Invited researchers shouldn't need a GitHub account." Decision 8 keeps
  this true in the end.
- The alternative "change files edited through pull requests on GitHub",
  which was set aside. The difference now is that the editor and a bot
  write the files, and nobody edits them on GitHub.

## 9. Set aside

These aren't scenarios in section 5, since nothing in them is worth
following through.

- **VocBench and RDF Delta,** for the reasons in the plan.
- **A git-like database** such as TerminusDB or Dolt: a new database for a
  problem that files solve.
- **Writes to the stored database between releases,** as the plan decided.
  Scenario 5.5 shows changes early without them.
- **A second site built from `master`** (E5), if scenario 5.5 holds.
- **A small database for proposals** (S8), and a graph for each proposal
  in TDB2 (S9).

## 10. What was checked

This says how far each fact in the document can be trusted.

**Checked here**

- The role API returns every permission for you and `read` for an account
  with no tie to the repository (two `gh api` calls).
- The `master` branch is unprotected.
- The EDN reader keeps metadata on a vector (in the running REPL).
- Pending changes are only in an atom, the editor's routes are
  development-only, and the check reads its body with `read-changes`
  (read in the code).
- The check lays a Jena `Delta` over the `dn:` graph (`db/shapes.clj`).
- The times and the counts of sections 5.5 and 5.8, in the running
  development server and read-only. The layered database was read inside
  one outer read transaction, with one added value.

**Read in documentation, not tried**

- A GitHub App can make user tokens and write files with an installation
  token. Issue links take `title`, `body` and `labels`.
- The merge queue, the hosted runner's size and the 2 GiB limit on a
  release asset.
- oauth2-proxy's limits for GitHub and its use behind Caddy.
- WAYF's code flow, its fixed claims and the sponsor statement. Some of
  WAYF's older pages only describe another flow.
- ORCID's public API and its terms.
- Pedestal's CSRF interceptor in 0.8.
- Zenodo's DOIs for GitHub releases, in GitHub's documentation.
- Wikidata's CC0 requirement.
- GitHub's PKCE support and the state of its token endpoint, from a
  community discussion of July 2025.

**Not checked**

- A layered database outside an outer transaction, with many changes,
  with removals, and with the caches rebuilt for it.
- The licence terms of Wikibase Cloud.
- Whether GitHub's token endpoint can be called from a browser today.
- The `value` parameter of GitHub's new-file page.
- The role a triage user gets from the role API, though the documentation
  names it.
- Whether a build fits on a free runner, and the size of the zipped
  database.
- The number of editors and proposals to expect.

## Sources

- GitHub: [collaborators API](https://docs.github.com/en/rest/collaborators/collaborators),
  [user tokens of a GitHub App](https://docs.github.com/en/apps/creating-github-apps/authenticating-with-a-github-app/generating-a-user-access-token-for-a-github-app),
  [refreshing them](https://docs.github.com/en/apps/creating-github-apps/authenticating-with-a-github-app/refreshing-user-access-tokens),
  [contents API](https://docs.github.com/en/rest/repos/contents),
  [issue links](https://docs.github.com/en/issues/tracking-your-work-with-issues/using-issues/creating-an-issue),
  [merge queue](https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/configuring-pull-request-merges/managing-a-merge-queue),
  [hosted runners](https://docs.github.com/en/actions/reference/runners/github-hosted-runners),
  [releases](https://docs.github.com/en/repositories/releasing-projects-on-github/about-releases),
  [terms of service](https://docs.github.com/en/site-policy/github-terms/github-terms-of-service),
  [creating files](https://github.blog/news-insights/the-library/creating-files-on-github/)
- GitLab: [the `value` parameter described as GitHub's](https://gitlab.com/gitlab-org/gitlab/-/issues/337038)
- oauth2-proxy: [GitHub provider](https://oauth2-proxy.github.io/oauth2-proxy/configuration/providers/github),
  [Caddy](https://oauth2-proxy.github.io/oauth2-proxy/configuration/integrations/caddy)
- Caddy: [forward_auth](https://caddyserver.com/docs/caddyfile/directives/forward_auth)
- WAYF: [code flow for services](https://wayf.dk/en/oidc-code-flow-now-supported-services-wayf),
  [OIDC configuration](https://wayf.dk/en/oidc-configuration-wayf),
  [connecting a service](https://wayf.dk/en/node/49),
  [SAML2jwt](https://wayf.dk/en/saml2jwt-connects-your-sp-wayf-few-lines-code)
- ORCID: [public API](https://info.orcid.org/documentation/features/public-api/)
- Pedestal: [CSRF interceptor](https://cljdoc.org/d/io.pedestal/pedestal.service/0.8.1/api/io.pedestal.http.csrf)
- Quit Store: [repository](https://www.github.com/AKSW/QuitStore)
- Open English WordNet: [the 2019 paper](https://aclanthology.org/2019.gwc-1.31.pdf),
  [a fork's README on building from YAML](https://www.github.com/ekaf/english-wordnet)
- Zenodo and GitHub: [referencing and citing content](https://docs.github.com/en/repositories/archiving-a-github-repository/referencing-and-citing-content)
- GitHub and PKCE: [community discussion 15752](https://github.com/orgs/community/discussions/15752)
- Wikidata: [lexicographical data](https://www.wikidata.org/wiki/Wikidata:Lexicographical_data),
  [a 2025 paper on Wikibase and licences](https://aclanthology.org/2025.ontolex-1.5.pdf)
- Datomic's `with`: [a forum thread that shows it](https://forum.datomic.com/t/using-d-with-on-past-database-value-from-d-as-of/1437)
