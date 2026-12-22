# Cross-PoS hypernymy in DanNet

This is a record of how the hypernyms across parts of speech were sorted for
the release of 2026-09-21
([#146](https://github.com/kuhumcst/DanNet/issues/146)), and of the pairs
that still wait for a review
([#153](https://github.com/kuhumcst/DanNet/issues/153)).

Two groups of pairs are involved:

- **A:** the 5,636 triples of `dns:crossPoSHypernym`, a relation that DanNet
  made for these pairs.
- **B:** 596 plain `wn:hypernym` pairs whose synsets differ in part of
  speech. The shape `dns:HypernymPOSShape` warns about them.

## Decisions

| Group | Pairs | Decision |
|---|---|---|
| A1: the target is a quality noun | 5,413 | now `wn:attribute` |
| A2: verb phrases tagged as adjectives | 2 | part of speech corrected, now `wn:hypernym` |
| A3: pertainym and participle pairs | 117 | removed |
| A4: nominalised adjectives and register labels | 104 | kept, waiting for review |
| B1: verb phrases tagged as nouns | 110 | 107 corrected, 3 left |
| B2: synsets with words of several parts of speech | 149 | waiting for review |
| B3: the `{2ndOrder}` placeholder | 52 | fixed in the release of 2026-08-21 |
| B4: other cross-PoS pairs | 285 | waiting for review |

## Why the pairs could be sorted by rule

The GWA documents EuroWordNet's `XPOS_Hyponymy` under the name `attribute`,
so A1 only renames the links.

DanNet's own specification (Pedersen et al. 2011) has no cross-PoS hyperonym
in its relation inventory (§3). It says that about 30% of the material came
from a semiautomatic process (§1), which took the hypernyms from the genus
of DDO's definitions (§2), and that only 2% was validated (§7).

The 5,636 triples point to only 72 synsets, so each target could be judged
by hand.

## A1: `wn:attribute`

The target is a quality or property noun, e.g. {egenskab}, {karaktertræk} or
{farve}. GWA's `attribute` links an adjective to the noun that it is a value
of. 4,338 of the pairs point to {egenskab} alone.

## A2 and B1: corrected parts of speech

A verb phrase under a verb hypernym can't be a noun or an adjective, so the
tag was wrong and the relation was right.

- A2 is {gøre rent} and {gøre sig til gode}.
- B1 is the 107 synsets (113 words) where every lemma is a multiword phrase,
  e.g. {slå mønt} under {fremstille}.
- Three candidates aren't verb phrases and were left: {over kors},
  {i pleje} and {skåret (bygget, ..) over samme læst}.

## A3: removed

Pairs such as {kvartårlig} → {år} and {hjelmklædt} → {klæde}. GWA's
`pertainym` and `participle` are relations between senses, and DanNet has no
relation between synsets that fits.

## A4: kept for review

An earlier conversion to `wn:classified_by` was withdrawn, since that
relation is for numeral classifiers (Morgado Da Costa & Bond 2016). The 104
pairs are of four kinds:

| Kind | Pairs | Example | Likely fix |
|---|---|---|---|
| languages | 62 | {koreansk} → {sprog} | correct the part of speech |
| people | 13 | {hjemløs} → {person} | correct the part of speech |
| register labels | 26 | {helvedes} → {bandeord} | `wn:exemplifies` |
| fixed expressions | 3 | {en lille sort} → {kaffe} | correct the part of speech |

A corrected part of speech needs evidence from DDO that the word is used as
a noun, so none was changed by rule. The pairs stay as
`dns:crossPoSHypernym`, since none of the 104 synsets has another hypernym.
The WN-LMF export leaves that relation out.

## B2: synsets with several parts of speech

The words of one synset differ in part of speech, e.g. {knalde brikker;
sove}, so the shape warns although the two synsets share a part of speech.
The 149 pairs come from 81 synsets, and 58 of them have no majority to
correct towards.

## B3: `{2ndOrder}`

The only word of `dn:synset-42970` had empty IRIs as its part of speech. The
release of 2026-08-21 removed them. The 52 hypernym links are unchanged.

## B4: the remainder

Nouns under verbs ({filtrering} → {fjerne}), verbs under nouns ({tilsvine} →
{talehandling}) and nouns under adjectives ({karmin} → {rød}). Each pair
needs a new hypernym, another relation, or both.

## What is open

538 pairs wait for a lexicographer: A4, B2 and B4.

| File | Contents |
|---|---|
| `vejledning-da.md` | the reviewer's guide, in Danish |
| `2d-cross-pos-taxonomy.xlsx` | the 285 pairs of B4 |
| `a4-deferred-crosspos.xlsx` | the 104 pairs of A4 |
| `2a-verb-phrase-pos-flip.xlsx` | the 110 pairs of B1, as a record |

Run `regenerate!` in `dk.cst.dannet.crosspos-review` to write the first two
workbooks again from the database. It keeps what the reviewer has entered.
B2 has no workbook yet.

## Sources

- Global WordNet Association, [relation
  documentation](https://globalwordnet.github.io/gwadoc/): `attribute`,
  `classified_by`, `exemplifies`, `pertainym` and `participle`.
- Pedersen et al. (2011), [Lingvistiske specifikationer for DanNet Version
  2](https://cst.ku.dk/projekter/dannet/dannetspecifikationer_v2.pdf).
- Morgado Da Costa & Bond (2016), [Wow! What a Useful Extension! Introducing
  Non-Referential Concepts to
  Wordnet](https://aclanthology.org/L16-1685.pdf), LREC 2016.
- Vossen, ed. (1999), [EuroWordNet General
  Document](https://globalwordnet.github.io/gwadoc/pdf/EWN_general.pdf).
- Fellbaum, ed. (1998), *WordNet: An Electronic Lexical Database*, MIT
  Press.
