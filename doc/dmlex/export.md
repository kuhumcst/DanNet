# The DMLex export

DanNet is exported as [OASIS DMLex 1.0][DMLex] in XML and in JSON, in a
Danish and an English variant. This page has the rules of the conversion.
The code is in
[db.export.dmlex](/src/main/dk/cst/dannet/db/export/dmlex.clj), and
[findings.md](findings.md) says what the work showed about the standard.

## What the export holds

| Source | Contribution |
|---|---|
| DanNet | entries, senses, definitions, examples, relations |
| COR | inflected forms and their norm status |
| DDS | the sentiment of a word or a sense |
| COR.SEM | sense ids, FrameNet frames, polysemy patterns, simple ontological types, centrality |
| Open English WordNet | the English equivalents of a headword |
| CILI | English definitions, in the English variant only |

All of it is in one file, so that a consumer doesn't have to join the
datasets again.

A variant is a zip of the XML file, the JSON file, `metadata.json`,
`presentation.json`, the licence and a README. The English variant has the
tag descriptions in English and adds the CILI definitions. The headwords
are Danish in both, so `langCode` is `da` in both.

## From DanNet to DMLex

| DanNet | DMLex |
|---|---|
| word | `entry`, with the local name of its URI as `id` |
| written form | `headword` |
| part of speech | `partOfSpeech` on the entry |
| sense | `sense`, with the local name of its URI as `id` |
| synset | a `labelTag` on each of its senses, and a `synonym` relation |
| definition of the synset | `definition` on each of its senses |
| example of a sense | `example`, with DDO as its source and the headword marked |
| relation between two synsets | one `relation` with the senses of both as members |
| label of the synset | `indicator` on the sense |
| COR form | `inflectedForm`, with the inflection code as `tag` |
| variant of a multiword expression | `inflectedForm` without a `tag` |
| lemmas of the Open English WordNet synset with the same ILI | `headwordTranslation` |

- **Synsets.** DMLex has no object for a synset. Each synset is a `labelTag`
  of the type `synset`, with the synset URI and its ILI as `sameAs`. A synset
  with two or more senses is also a `synonym` relation.
- **Relations.** A relation between two synsets is one `relation` that has
  every sense of both as a member, with the names of the relation and of its
  inverse as roles. One relation for each pair of senses would make very
  large files, and one sense for each synset would lose the other members.
  Only one direction of each pair of inverse relations is exported (see
  `exported-relations`).
- **Members stay in the file.** The XML schema makes every member reference
  local, so a relation to another dataset can't be a DMLex relation. The
  property `wn:ili` claims identity and becomes a `sameAs`. The links
  `wn:eq_synonym`, `dns:eqHypernym`, `dns:eqHyponym` and `dns:eqSimilar` are
  left out.
- **Identifiers.** An `id` is the same in the XML and in the JSON and stays
  the same between releases. Words that share a headword and a part of
  speech get a `homographNumber` in the order of their URIs. Those numbers
  shift when such a group gains or loses a word.
- **Indicators.** The indicator of a sense is its synset label without the
  braces and the DDO markers, e.g. `hund, køter, vovhund`. When two senses
  of an entry would get the same indicator, both keep the markers, and when
  those are the same too, neither has one.

## Labels

The file declares every tag that a label uses, with a `sameAs` URI where one
exists.

| Type | From | On |
|---|---|---|
| `synset` | the synset of the sense | sense |
| `ontologicalType` | `dns:ontologicalType`, as one `dnt:` tag | sense |
| `simpleOntologicalType` | COR.SEM, as `cor.sem:` tags | sense |
| `lexfile` | `wn:lexfile` | sense |
| `domain` | `dc:subject` | sense |
| `frame` | the FrameNet frames of COR.SEM, as `frame:` tags | sense |
| `polysemyPattern` | COR.SEM, as `dnp:` tags | sense |
| `gender` | `dns:gender`, the gender of the person that the synset denotes | sense |
| `register`, `temporal`, `frequency` | `lexinfo:register`, `lexinfo:dating`, `lexinfo:frequency` | sense |
| `usage` | `lexinfo:usageNote`, in DanNet and in COR.SEM | sense |
| `sentiment`, `sentimentValue` | the polarity in DDS and its value from -3 to 3 | entry and sense |
| `centrality` | COR.SEM | sense |
| `corsem` | the id of the matching COR.SEM sense | sense |
| `source` | the page of the word or the sense in DDO, as `sameAs` | entry and sense |
| `norm` | the norm status of a COR form | inflected form |

A word or a sense with more than one polarity gets no sentiment labels. One
with several values, or with a value that disagrees with its polarity, only
gets the polarity.

## Modules

The export uses every module except Etymology. Crosslingual holds the
English equivalents, and Annotation marks the headword in an example. Both
files are validated against the full schemas (see "Validating DMLex" in the
[README](/README.md)).

## Left out on purpose

- **DMLex RDF.** DanNet's data is RDF already, so a third serialization
  would add nothing.
- **Inconsistent data.** The export leaves it out and doesn't repair it,
  e.g. a word without a written form, or an ILI that two synsets claim. A
  correction in DanNet reaches the export at the next release.
- **The relation `dns:subsumed`.** It holds between senses, and its objects
  aren't in DanNet.
- **The DSL id of a sense (`dns:dslSense`) and the `skos:altLabel` of a
  merged sense.** DMLex has no property for a bare id or for an alternative
  label.
- **The inheritance markers.** An inherited relation is exported like any
  other, since DMLex has no property for where a relation comes from.
- **The licence and the display settings.** DMLex has no place for either,
  so they are in `metadata.json` and `presentation.json`.

[DMLex]: https://docs.oasis-open.org/lexidma/dmlex/v1.0/os/dmlex-v1.0-os.html "DMLex Version 1.0"
