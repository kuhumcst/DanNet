# Sense and synset labels

The label of a sense is its lemma and its place in [Den Danske Ordbog][DDO] (DDO), e.g. `brød_1§1b`.

| Part | Meaning | Example |
|------|---------|---------|
| Number before `§` | The homograph number in DDO, when several headwords are spelled the same | `bag_2§1` |
| Number after `§` | The number of the definition | `brød_1§2` |
| Letter | The subdefinition | `brød_1§1b` |
| `(N)` | One of several senses of a word that would otherwise have the same label | `majestæt_§1(1)`, `majestæt_§1(2)` |

- In a multiword expression, the place follows the word that DDO lists the expression under, e.g. `bryde brødet_1§6`.
- A sense without a place in DDO only has the lemma, e.g. `folkemasse`.
- The label of a synset lists the labels of its senses, e.g. `{bag_2§1; bagværk_§1; brød_1§1b}`. Its `dns:shortLabel` has two of them at most, e.g. `{bagværk_§1; brød_1§1b; …}`.
- The label of a word is the lemma in quotes, e.g. `"brød"`.
- The senses of COR.SEM have the sense number of that dataset, e.g. `brød_01`.

[DDO]: https://ordnet.dk/ddo "Den Danske Ordbog"
