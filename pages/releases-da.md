# Versioner
De nye DanNet-versioner bruger udgivelsesdatoen som versionsnummer, formateret som `YYYY-MM-DD`.

## **SNAPSHOT**: Koblinger til Open English WordNet
* 10 `wn:eq_synonym`-koblinger pegede på synsets, som ikke findes i 2025-udgaven af Open English WordNet (OEWN). De er rettet sådan:
  * 5 pegede på egennavne, som OEWN har flyttet til Open English Namenet, f.eks. månen for {måne}. Koblingerne er fjernet, men synsettene beholder deres `wn:ili`. {vest} mister også sin ILI for Vesten (the Occident), da det er verdenshjørnet.
  * {chimpanse} pegede på slægten Pan, som også er flyttet. Det kobles nu til arten chimpanse.
  * 4 pegede på synsets for verber, som OEWN har slået sammen med andre. Koblingerne peger nu på de sammenlagte synsets, f.eks. "ache; hurt; suffer" for {lide}, og hvert DanNet-synsets `wn:ili` er nu det sammenlagte synsets ILI.

## **2026-10-02**: Genskabte data fra DanNet 2
* De 268 relationer, som DanNet 2.2 negerede, er nu `owl:NegativePropertyAssertion`-ressourcer ([Github issue #216](https://github.com/kuhumcst/DanNet/issues/216)), f.eks. er {ikkeryger} ikke agent for {ryge}. CSV-udgaven af DanNet 2.2 viste dem som almindelige relationer, så de har været påstået fra 2023 og indtil nu.
* 19629 brugseksempler fra DanNet 2, som gik tabt ved konverteringen i 2023, er tilbage, og 573 eksempler, som den satte på den forkerte betydning, er fjernet. 109 eksempler, som ikke passer til én bestemt betydning, er udeladt.
* 3644 nye `wn:eq_synonym`-koblinger til Open English WordNet svarer til de eksisterende `wn:ili`-koblinger. 245 tvetydige ILI-koblinger har indtil videre ingen.
* WN-LMF-eksporten giver kun et synset en ILI, når det har præcis én `wn:ili`, og intet andet synset deler den (6166 ILI'er).
* 41 betydninger, som DSL delte i én læsning pr. synset, har fået deres register fra DanNet 2 tilbage, f.eks. "gl." på {anstalt}.
* 18 DDS-valører på betydninger, som ikke længere findes, er flyttet til de betydninger, der erstattede dem.
* Befolkningssynsettene for Nordkorea, Congo og Republikken Congo har fået deres betydninger tilbage, og det samme har {besiddelse; eje; ejendom} for eje. En tidligere sammenlægning af dublerede betydninger havde flyttet dem til et andet synset.
* {e-maile; maile} har fået sin definition og ontologiske type tilbage.
* 64 synset-ID'er, som ikke længere bruges, peger nu på det synset, der erstattede dem, via `dns:subsumed`. De 52 tomme stubbe fra de dubletter, der blev fjernet i 2023, er væk.
* Hjemmesiden viderestiller nu et gammelt ID til den ressource, der har indlemmet det. Andre DanNet-ID'er uden data giver 404.
* ILI'en for {dumdristig} sad på synsettets ID fra DanNet 2.2 og sidder nu på det nuværende synset.
* 76 flerordsudtryk har en `dns:stressedRep` med tryktegnet fra DDO, f.eks. "se ˈtil" ved siden af den skriftlige form "se til". Rester af tryktegn i 20 former og 56 etiketter, f.eks. "rive løs/'fri", er fjernet.
* Build-hashen i datasættets metadata bruger nu `dns:build` i stedet for `dn:build`, og `dns:dslSense` (DDO-betydnings-ID'et for delte betydninger) er igen defineret i skemaet.
* `lime:lexicalEntries` tæller nu også de 45 affikser (62039 opslag).
* Nye SHACL-shapes markerer synsets med mere end én `wn:ili` (385) og synsets med to `eq*`-relationer til samme synset (29) og advarer, når en `wn:ili` ikke passer til `wn:eq_synonym` (18). Disse tilfælde venter på gennemgang.
* [doc/relation-mapping.md](https://github.com/kuhumcst/DanNet/blob/master/doc/relation-mapping.md) beskriver, hvad hver relation fra DanNet 2.2 blev til fra udkastet i 2021 til denne version.

## **2026-09-21**: COR.SEM, FrameNet og rettelser på tværs af ordklasser
* Betydningsinventaret COR.SEM (1.0, CC0) er nu et ledsagende datasæt ([Github issue #207](https://github.com/kuhumcst/DanNet/issues/207)): 41993 betydninger koblet til deres COR-ord og til deres DanNet-synsets via `dns:linkedSynset` (40192 koblinger; 4647 betydninger har intet synset i DanNet).
  * Hver betydning bærer sit kuraterede DanNet-overbegreb som `dns:hypernymAnchor` (45568 koblinger) samt en FrameNet-ramme (8806 betydninger), valør, en forenklet ontologisk type, et systematisk polysemimønster (1608 betydninger), emne, brugsrestriktion og centralitet, hvor COR.SEM har dem.
  * 34561 betydninger er matchet én til én med DanNet-betydninger som `dns:eqSense`, 4860 løsere som `dns:eqNearSense`.
  * 96 synset-par, der udgør et polysemimønster, er koblet med `dns:alternatesWith`, eller `dns:alternatesTo`/`dns:alternatesFrom` når læsningernes rækkefølge kendes.
* FrameNet 1.7's rammer (1221 rammer, 11428 rammeelementer, 109 semantiske typer, syv relationer mellem rammer) er et nyt datasæt på wordnet.dk/framenet, konverteret fra PreMOn (CC BY-SA 4.0). COR.SEM-betydningernes rammer vises på deres DanNet-synsets.
* Ontologiske typer er nu 259 navngivne `dnt:`-ressourcer som `dnt:Human-Object` i stedet for anonyme samlinger; `dns:ontologicalTypeOf` viser en types synsets.
* DDO's emnekoder i `dc:subject` er nu fulde navne på dansk og engelsk, f.eks. er "zoo" nu "zoologi"@da og "zoology"@en.
* `dns:crossPoSHypernym` er erstattet ([Github issue #146](https://github.com/kuhumcst/DanNet/issues/146)): 5413 af dens 5636 tripler er nu `wn:attribute`, 117 uden en gyldig GWA-relation er fjernet, 104 beholdes indtil gennemgang.
* 107 verbalfrase-synsets mærket som substantiver, f.eks. {slå mønt}, har fået deres 113 ord ommærket til verber ([Github issue #153](https://github.com/kuhumcst/DanNet/issues/153)).
* COR-ord kobles nu til DanNet-betydninger via `dns:linkedSense` i stedet for `ontolex:sense`, som stadig udledes ved inferens.
* `synsets.csv` indeholder nu alle synsets; de 9789 uden definition og de 746 uden ontologisk type har tomme felter.
* DanNet kan også hentes som [DMLex 1.0](https://docs.oasis-open.org/lexidma/dmlex/v1.0/dmlex-v1.0.html) i en dansk og en engelsk variant med COR og DDS inkluderet.
* 624 synsets, som kun optrådte som mål for andre synsets relationer (f.eks. {krydre_§1}), manglede typen `ontolex:LexicalConcept` og manglede derfor i CSV-eksporten, statistikken og som egentlige synset-sider. De har nu fået typen, hvilket hæver `lime:concepts` fra 69851 til 70475.
* De 17 betydninger uden etiket, som alle hører til disse synsets, har fået ordets skriftlige form som etiket, og deres synsets er ommærket.

## **2026-08-21**: COR genopbygget fra kilderne + datarettelser
* COR-datasættet bygges nu fra de filer, som Dansk Sprognævn udgiver, hvilket opdaterer COR₁ fra version 1.02 (2022) til 1.5.1.0. COR.EXT er fortsat 1.0. Versionerne angives via `dc:hasVersion`.
  * 683 COR-lemmaer er tilføjet, og 367 er fjernet. Links til DanNet er omdirigeret via DSN's ændringslogger, hvor lemmaer er blevet flettet, flyttet eller erstattet.
  * En COR-forms normeringsstatus er nu en `rdfs:comment` ("unormeret" eller den nye "ikke normeret, men sandsynligvis korrekt") i stedet for en del af dens etiket.
  * Suffikser, præfikser og lydord i COR har nu typerne `lexinfo:Suffix`, `lexinfo:Prefix` og `olia:OnomatopoeticWord` i stedet for at have disse klasser som `lexinfo:partOfSpeech`.
* 10 dublerede synsets, der delte en betydning, er blevet flettet, og 68 betydninger delt af to forskellige synsets er blevet delt op ([Github issue #209](https://github.com/kuhumcst/DanNet/issues/209)).
* 2620 `eq*`-relationer, der pegede på ILI-ressourcer, er blevet omdirigeret til de tilsvarende OEWN-synsets, og 25 dubletter er fjernet ([Github issue #205](https://github.com/kuhumcst/DanNet/issues/205)).
* Kun `wn:partOfSpeech` angives nu direkte i datasættet; `lexinfo:partOfSpeech` afledes via inferens ([Github issue #17](https://github.com/kuhumcst/DanNet/issues/17)).
* Omkring 2000 betydninger uden kildelink har fået et via `dns:source`, og alle DDO-kilde-URL'er peger nu på gammel.ordnet.dk ([Github issue #192](https://github.com/kuhumcst/DanNet/issues/192)).
* Manglende skriftlige repræsentationer er tilføjet til kanoniske former ([Github issue #203](https://github.com/kuhumcst/DanNet/issues/203)).
* 950 ord med ustabile midlertidige id'er har fået stabile id'er afledt af deres betydninger.
* De kunstige ord "TOP", "1stOrder" og "2ndOrder", som er levn fra EuroWordNets topontologi, er blevet fjernet. Deres synsets består.

## **2026-08-03**: Dataoprydning, licenser og skemaopdateringer
* 14 tripler med omvendt eller selvmodsigende del-helhed-retning er blevet fjernet, f.eks. pølser angivet som dele af {dyr} frem for stof i det. De blev fundet ved hjælp af nye SHACL-shapes for meronymi.
* Alle DanNet- og COR-ressourcer har nu `skos:inScheme`, som linker dem til RDF-ressourcen for det datasæt, de tilhører, på samme måde som OEWN markerer skematilhørsforhold. DDS er udeladt, da det kun annoterer DanNet-ressourcer.
* Arvemarkeringer er nu anonyme ressourcer (blanke knuder) frem for navngivne `dn:inherit-*`-ressourcer. De er synset-metadata, så en unik IRI havde ingen funktion.
* `dns:shortLabel` er blevet genereret på ny for alle synsets. De gamle korte etiketter var afledt af korpusfrekvenser og udelod ofte homografbetydninger såsom `hund_1§1`; de nye er afledt af selve synset-etiketten.
* OEWN-etiketterne er nu skabt på baggrund af 2025-versionen af Open English WordNet, og GWA-skemaet er opdateret fra `wn-lemon` 1.2 til 1.4.
* Hvert datasæt angiver nu eksplicit sin egen licens: DanNet og DDS som CC BY-SA 4.0, COR som CC0 1.0 og OEWN-udvidelsen som CC BY 4.0. De fulde licenstekster og en README følger nu med inde i selve download-filerne.
* Datasætbeskrivelserne indeholder nu statistik i Open English WordNet-stil (`lime:lexicalEntries`, `lime:lexicalizations`, `lime:concepts` og gennemsnit) samt `void:triples`-optællinger for DanNet, DDS og COR.

## **2025-07-03**: Forbedret validitet af WN-LMF
* WN-LMF-eksporten valideres nu korrekt i henhold til outputtet fra `wn` kommandolinjeprogrammet.
  * De fundne problemer og eliminationsprocessen er dokumenteret i [Github issue #146](https://github.com/kuhumcst/DanNet/issues/146).
* Dublerede betydninger er blevet flettet. Deres synsets er blevet ommærket og relinket til COR.
* Dublerede former er blevet fjernet.
* Synset-selvreferencer er blevet fjernet.
* For adjektiver, hvor `wn:hypernym`-relationen krydser ordklassegrænser, er denne relation blevet erstattet med den specialdesignede `dns:crossPoSHypernym`, som kan bruges til at skabe noget, der minder om hypernymiske relationer på tværs af forskellige ordklasser.
  * **BEMÆRK:** Andre cross-PoS-hyperonymer er *ikke* blevet ændret i denne udgivelse, men de er udelukket fra WN-LMF-formatet indtil videre, da disse relationer teknisk set er ugyldige, når de er markeret som `wn:hypernym`.
* Dublerede ILI-links er blevet udelukket fra WN-LMF-formatet.
  * 1194 synsets i DanNet er linket til de samme ressourcer i `CILI`, hvilket ikke er en gyldig brug af relationen `wn:ili`!
* Afledte `wn:hyponym`-links er nu *inkluderet* i WN-LMF-formatet.
* `dns:supersense` er nu `wn:lexfile`, den tilsvarende relation i GWA-skemaet.
  * Det engelske WordNet brugte faktisk ikke denne relation tidligere, men vil nu gøre det i fremtidige udgivelser (efter vores forespørgsel).
* Forskellige mindre manuelle udelukkelser af synsets i WN-LMF-formatet for at opfylde valideringskrav.
* OEWN-etiketterne er nu skabt på baggrund af 2024-versionen af Open English WordNet.
* Synset indegrees er blevet genberegnet.

## **2024-08-09**: Supersenses + OEWN-opdatering
* Tilføjede 71055 Supersenses til DanNet, primært baseret på en mapping skabt til SemDaX-korporaet.
  * Omkring 300 af disse er "rettet" efter hypernym til forskel fra mappingen.
  * Yderligere 3793 af disse er blevet til på baggrund af en ny mapping af ikke-mappede synsets.
* Tilføjede valør/sentiment til 183 synsets taget fra det gamle DanNet 2 connotation-data.
* De eksisterende links til 2022-udgaven af Open English WordNet er blevet erstattet af links til 2023-udgaven (nye synset-ID'er)
* OEWN-udvidelsesdatasættet er blevet opdateret sådan at det bruger de nye OEWN-synset-ID'er.

## **2024-06-12**: WN-LMF som alternativt format
* På baggrund af en forespørgsel via Github er WN-LMF nu blevet tilføjet som et alternativt format. Den nye fil, `dannet-wn-lmf.xml.gz`, kan bruges direkte i software som [goodmami/wn](https://github.com/goodmami/wn) (se også: [eksempel på Github](https://github.com/kuhumcst/DanNet/blob/master/examples/wn_lmf_query.py)). Desværre understøtter WN-LMF ikke det fulde sortiment af data som findes i DanNet; eksempelvis er vores ontologiske typer ikke at finde i dette format og det samme gælder DanNet-specifikke relationer som `bruges til`.
* I alt 1906 dårlige kildehenvisninger til DDO er blevet fjernet fra datasættet. Disse `dns:source`-relationer var blevet oprettet automatisk baseret på ID'er der udelukkende eksisterer i DanNet, så derfor kan der ikke kildehenvises til DDO.
* 88 Synset-definitioner er rettet således at opdelingen mellem titler og embeder er korrekt.
* Synset indegrees er blevet genberegnet.

## **2024-04-30**: Forbedret CSV-eksport + andre små rettelser
* CSV-eksporten er blevet forbedret ved...
    1. ... at fjerne tilstedeværelsen af interne ID'er i `synsets.csv` (der henviser til ontologityper) og i stedet erstatte dem med den konkrete sammensætning af ontologityper.
    2. .. at inkludere leksikale opslag i `words.csv`, som tidligere fejlagtigt blev udeladt.
* Nogle leksikale opslag, der tidligere var af den generiske type `ontolex:LexicalEntry`, har nu mere specifikke typer, f.eks. `ontolex:Word`, `ontolex:MultiWordExpression` eller `ontolex:Affix`.
* Nogle af ordklasserne for adjektiver tilføjet i udgivelsen `2023-05-11` manglede en ordklasse-relation og/eller forvekslede to separate relationstyper; dette er nu blevet rettet.

## **2023-11-28**: Korte etiketter
* `dns:shortLabel`-varianter af de eksisterende synset-labels (afledt fra bl.a. ordfrekvenser fra [DDO](https://ordnet.dk/ddo)) er blevet tilføjet til DanNet-datasættet.
* `dns:source` bruges nu igen til at linke til oprindelige opslagskilder som f.eks. DDO. Brugen af `dc:source` var både problematisk ift. skemadefinitionen samt det irritationsmoment at `dc` i visse tilfælde skaber forvirring når det bruges som RDF-præfiks, da det kan være hardcoded til en bestemt IRI.
* Nogle sense-etiketter havde ved en fejl mistet deres sprog (@da) og dette er nu udbedret.

## **2023-09-28**: Rettelse af domain topic-relationen
* `wn:has_domain_topic`-relationen har været brugt i stedet for `wn:domain_topic` i DanNet-datasættet. Dette er nu blevet rettet.

## **2023-07-07**: Tusinder af nye links samt skemaopdateringer
* DanNet har nu omkring 10K nye links til [CILI](https://github.com/globalwordnet/cili), som også linker til OEWN og andre WordNets.
* Flere nye relationer ( `dns:eqHypernym`, `dns:eqHyponym` og `dns:eqSimilar` ) er blevet tilføjet, da `wn:ili` og `wn:eq_synonym` ikke var nok til at beskrive de relationer vi har mellem forskellige WordNets nu.
* DanNet-synsets har nu også de rå DDO-domæneværdier fra DSL, der fandtes i gamle versioner af DanNet. Disse repræsenteres med  `dc:subject`-relationen.
* Derudover er kønsdata fra de gamle versioner af DanNet også nu inkluderet. Det kan findes via den nye `dns:gender`-relation.
* For at gøre det lettere at navigere i grafen på DanNet-hjemmesiden er en ny relation, `dns:linkedConcept`, blevet tilføjet til DanNet-skemaet. Denne relation er den omvendte relation af `wn:ili` og kan afledes i den store graf der kan udforskes på wordnet.dk/dannet.

## **2023-06-01**: ~5000 links til Open English WordNet
* Skemaoversættelserne er blevet opdateret.
* Omtrent 5000 links er blevet tilføjet, som linker DanNet med [Open English WordNet](https://github.com/globalwordnet/english-wordnet) eller indirekte via [CILI](https://github.com/globalwordnet/cili).
* OEWN-datasættet har fået et medfølgende datasæt der indeholder genererede etiketter for synsets, betydninger og ord.
* `dns:dslSense` og `dns:source` er fjernet fra DanNet-skemaet (`dns:source` erstattes med `dc:source`)

## **2023-05-23**: DDS/COR-forbedringer & links til DDO
Følgende ændringer af vores datasæt vil være tilgængelige i næste version:

* Mange DanNet-ord og -betydninger er blevet forbundet med [DDO](https://ordnet.dk/ddo) via den nye `dns:source`-relation.
* Uofficielle bøjningsformer der er til stede i COR-datasættet er blevet markeret således i deres `rdfs:label`.
* Diverse mindre ændringer af COR-datasættet.
* DDS-datasættet bruger nu 32-bit `float` i stedet for `double` hvilket resulterer i en mindre RDF-eksport, da denne datatype ikke kræver særlig kodning i .ttl-filer.

## **2023-05-11**: Det nye DanNet
Der er for mange ændringer i denne første version til at opremse dem alle på en kortfattet måde:

* Omkring 5000 nye betydninger er blevet tilføjet, primært adjektiver.
* Der er blevet ryddet op i mange uoverensstemmelser og andre uønskede egenskaber i datasættet.
* Hele DanNet er nu konverteret over til Ontolex-standarden og bruger relationerne fra Global WordNet Association.
* DanNet er nu "RDF-native"; RDF-skemaer er også tilgængelige og dækker bl.a. ontologiske typer.
* De DSL-afledte DanNet-ID'er oversættes nu til egentlige RDF-ressourcer der kan ses i en browser.
* Flere ledsagende datasæt kan også downloades, og de er også sammenføjet med de data der er på wordnet.dk.
* Yderligere datapunkter er også blevet afledt fra vores "bootstrap"-data, f.eks. omvendte relationer.
* Vores CSV-download er nu CSVW og inkluderer metadatafiler, der beskriver indholdet af kolonnerne.
* DanNet-datasættene er nu tilgængelige under en CC BY-SA 4.0-licens og projektets kildekode under en MIT-licens.
* ... og selvfølgelig er wordnet.dk/dannet nu DanNets nye hjem.

Udover arbejdet med selve DanNet, har vi også lavet nogle tilføjelser til Global WordNet Association's nye RDF-skema.
