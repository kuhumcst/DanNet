# Change files

A change file holds changes to the data of DanNet. The editor saves your
pending changes as one, the check reads one, and a release is built by making
the changes of every accepted file.

A file is EDN: a vector of changes, which are made in order. A comment starts
with `;`.

```clojure
[;; the lexicographer file of the dog synset
 {:retract #{[:dn/synset-3047 :wn/lexfile "noun.animal"]}
  :add     #{[:dn/synset-3047 :wn/lexfile "noun.Tops"]}}]
```

## A change

A change is a map with up to four keys:

- `:where` is a vector of patterns that lead to what the change touches.
- `:retract` is a set of the triples to retract.
- `:add` is a set of the triples to add.
- `:unreference` is a set of resources that nothing shall refer to.

A triple or a pattern is a vector of a subject, a predicate and an object.

## Terms

- **An IRI** is a keyword with one of DanNet's prefixes, e.g.
  `:dn/synset-3047` or `:wn/hypernym`. An IRI without a prefix is a string in
  angle brackets, e.g. `"<https://example.org/x>"`.
- **A text** is a string. A text in a language is written as
  `#rdf/langstring ["hund" "da"]`, and a value of another datatype as
  `#rdf/literal ["1" "http://www.w3.org/2001/XMLSchema#integer"]`.
- **A variable** is a symbol that starts with a question mark, e.g. `?form`.
- **The label of a new blank node** is a symbol that starts with an
  underscore, e.g. `_form`.

A subject is an IRI or a variable, a predicate is an IRI, and an object is an
IRI, a variable or a literal. The label of a new blank node can be a subject
or an object in `:add`.

## What a change means

A change means what this SPARQL update means:

```sparql
WITH dn: DELETE { retract } INSERT { add } WHERE { where . retract }
```

There is one condition. The patterns of `:where` and `:retract` together have
to match exactly once in the `dn:` graph, or the change fails. So a triple
that you retract has to be there. A change that the data has moved away from
fails, and doesn't do something else in its place.

An entry that you add a triple to has to be there as well, e.g.
`:dn/synset-3047`, unless the change makes the entry (see "New entries"). A
change to an entry that was removed in the meantime then fails too.

A change that fails stops its whole file: the build stops, and the check says
which change it was.

## Blank nodes

The label of a blank node doesn't last from one release to the next, so a
change finds a blank node with a variable. This one changes the written form
of a word:

```clojure
{:where   [[:dn/word-11021628 :ontolex/canonicalForm ?form]]
 :retract #{[?form :ontolex/writtenRep #rdf/langstring ["hund" "da"]]}
 :add     #{[?form :ontolex/writtenRep #rdf/langstring ["hunde" "da"]]}}
```

A variable as a subject has to be reached from an IRI, through the objects of
other patterns. A change then only touches what hangs off a named resource.
Every variable in `:add` has to occur in a pattern.

A blank node label in `:add` makes a new blank node. The label only means
something within its change. A new node has to be the object of an added
triple, so that it hangs off a resource:

```clojure
{:add #{[:dn/word-11021628 :ontolex/otherForm _form]
        [_form :ontolex/writtenRep #rdf/langstring ["hunden" "da"]]}}
```

## Removing a resource

`:unreference` is a rule and not a list. It retracts every triple that points
to one of its resources, as the graph has them when the change is made,
however many they are. A blank node that only pointed to them by that
property goes too, with its values.

So the removal of a resource names its own triples, which have to match, and
leaves what refers to it to the rule:

```clojure
{:retract     #{[:dn/sense-1 :rdf/type :ontolex/LexicalSense] ...}
 :unreference #{:dn/sense-1}}
```

## New entries

A change that adds the `rdf:type` of a resource without retracting one makes
a new entry. It fails when the data already has the resource.

In a file that you save from the editor, a new entry has a temporary ID such
as `:dn/new-synset-1`: `new-`, the kind of entry and a number. That ID only
means something inside the file. The entry gets a permanent ID, e.g.
`:dn/synset-e12`, when the file is accepted, and a release is never built
from a file with a temporary ID. Another `:dn/` ID that starts with `new-`
is refused.

## A file that is wrong

A file can come from anyone, so nothing that reads one trusts it:

- A text that isn't a vector of changes isn't a change file.
- A change of the wrong form is refused with the names of its problems, e.g.
  `not-a-predicate` for a keyword whose prefix DanNet doesn't have (see
  `problems` in change).
- The check and the editor take a file of up to 1 MB.
- A key that this version of DanNet doesn't know is refused, and never
  skipped (see "When the format changes").

The check, the editor and the build each say what is wrong in a line, and
make none of the changes of the file.

## The name of a file

A file is named after the time that it was saved at, e.g.
`2026-12-07T1015-changes.edn`. The files of a release are read in the order
of their names.

## The merged file

The changes repository also has `merged.edn`, which its merge job writes.
It holds the changes of every merged file in one vector, in the order of the
file names:

```clojure
{:release "2026-10-02"
 :files   [{:name "2026-11-10T1554-dangling-oewn-links.edn", :changes 10}
           {:name "2026-11-27T1406-stray-spaces.edn", :changes 2}]
 :changes [...]}
```

- `:release` is the release that the changes build on. A site or a build
  with another release refuses the file.
- `:files` lists the change files with the number of changes from each, so
  the first 10 changes above come from the first file.

A site with the editor and the build of a release read this file (see
`read-merged` in
[change.repository](/src/main/dk/cst/dannet/change/repository.clj)). A plain
change file isn't a merged file. A merged file isn't a change file either:
the check and the editor refuse one, and say that it is a merged file.

## When the format changes

Several copies of DanNet's code read and write these files: the site that
saves a file, the jobs of the changes repository, the site that checks a
file, and whatever reads `merged.edn`. They aren't always the same version.
So each of them refuses what it doesn't know:

- A change with a key that isn't one of the four is refused, by the check
  and by the jobs of the changes repository. A job would otherwise write the
  change to `merged.edn` without the key.
- The request of a check can be a map of `:changes` and a `:base` (see
  [the editor](/doc/editor.md)). Another key in it is refused. So is a key
  in a merged file that isn't one of the three above, and a key of one of
  its `:files` that isn't `:name` or `:changes`.

The message names the key (see `assert-known` in change). A file from a
newer version then stops where it is read, and the fix is to update the
copy of the code that is behind.

Three rules keep the files readable while the code changes:

- **A format only grows.** A new version of the code adds a key.
- **A new meaning gets a new key.** What a key means never changes, since
  the files of a release are written over months and read together.
- **A key is only removed right after a release,** when no merged change
  has it any more. The files in `released/` are only read for their IDs,
  whose form (`dn:synset-e12`) stays the same for good.

## The code

- [change](/src/main/dk/cst/dannet/change.cljc) has the functions that work on
  changes as data, e.g. `problems`, which checks the form of a change.
- [db.change](/src/main/dk/cst/dannet/db/change.clj) matches a change against
  a graph and makes it there.
- [The editor](/doc/editor.md) explains how the editor makes changes and how
  they are checked.
