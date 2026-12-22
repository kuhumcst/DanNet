# Etiketter for betydninger og synsets

En betydnings etiket består af lemmaet og dets plads i [Den Danske Ordbog][DDO] (DDO), f.eks. `brød_1§1b`.

| Del | Betydning | Eksempel |
|-----|-----------|----------|
| Tal før `§` | Homografnummeret i DDO, når flere opslagsord staves ens | `bag_2§1` |
| Tal efter `§` | Betydningsnummeret | `brød_1§2` |
| Bogstav | Underbetydningen | `brød_1§1b` |
| `(N)` | Én af flere betydninger af et ord, som ellers ville have samme etiket | `majestæt_§1(1)`, `majestæt_§1(2)` |

- I et flerordsudtryk står pladsen efter det ord, som DDO opfører udtrykket under, f.eks. `bryde brødet_1§6`.
- En betydning uden plads i DDO har kun lemmaet, f.eks. `folkemasse`.
- Et synsets etiket oplister etiketterne for dets betydninger, f.eks. `{bag_2§1; bagværk_§1; brød_1§1b}`. Dets `dns:shortLabel` har højst to af dem, f.eks. `{bagværk_§1; brød_1§1b; …}`.
- Et ords etiket er lemmaet i anførselstegn, f.eks. `"brød"`.
- Betydningerne i COR.SEM har datasættets eget betydningsnummer, f.eks. `brød_01`.

[DDO]: https://ordnet.dk/ddo "Den Danske Ordbog"
