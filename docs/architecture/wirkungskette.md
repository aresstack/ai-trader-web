# Von der Weltlage zur Aktie: Vorgänge und Wirkungskette

Die Weltlage sammelt Schlagzeilen zu **Vorgängen** („US-Zölle auf Halbleiter“, „Wahl in Frankreich“) und verfolgt
jeden Vorgang weiter: zu Ländern, Branchen und Firmen, je Schritt mit Begründung, Sicherheit und Quelle. Dazu kommt,
was die Kurse seit dem Vorgang gemacht haben. Alles steht in einem Dienst, den Fenster und Berater gemeinsam benutzen.

```java
WorldImpact world = context.research().find(WorldImpact.class).orElse(null);   // Arbeitsthread

for (WorldCase event : world.board().cases()) { … }                 // laufende Vorgänge, die meistgemeldeten zuerst
CaseImpact impact = world.impact(event, null);                     // Kette; null = Richtung, in die die Meldungen zeigen
impact.own();                                                      // betroffene Aktien aus Depot und Watchlists
world.company("Nvidia").ifPresent(share -> world.cases(share));    // umgekehrt: welche Vorgänge treffen diese Aktie
world.reaction(world.moments(event).get(0).time()).of(share, step.effect());   // Kurs seitdem, „Schon eingepreist?“
```

## Vorgänge

- `application/world/topics.txt` nennt die Vorgänge und ihre Wörter. Eine Meldung gehört zu jedem Vorgang, dessen
  Wörter in der Überschrift stehen; Themen „je Land“ ergeben je genanntem Land einen eigenen Vorgang. Die Datei
  erklärt sich im Kopf selbst und braucht zum Ergänzen keinen Code.
- `WorldCases` liest die Nachrichten der Weltlage (`WorldSituation`), bündelt sie und behält die Meldungen eines
  Vorgangs 120 Tage in `research/world/events.json`, weil die Nachrichtenquellen nach ein paar Wochen vergessen.
- Dieselben Worte innerhalb von 20 Stunden sind eine Meldung, auch mit „ROUNDUP:“ oder „WDH:“ davor und aus mehreren
  Quellen; sie behält ihre erste Uhrzeit und nennt alle Quellen.
- Jeder Vorgang hat zwei Richtungen in Worten („Zölle kommen oder steigen“, „Zölle werden gelockert“). Die neuesten
  Meldungen entscheiden, wohin er gerade läuft; ohne klare Mehrheit bleibt es offen.

## Wirkungskette

| Datei unter `application/impact` | Inhalt |
|---|---|
| `rules.tsv` | welche Branche oder Firma ein Vorgang trifft, wohin und warum |
| `country-rules.tsv` | warum er ein Land trifft, das die Meldungen nicht nennen |
| `exposures.tsv` | belegte Umsatz- und Einkaufsanteile einzelner Firmen nach Land |
| `sources.tsv` | die Quellen mit Datum und Adresse |
| `companies.tsv`, `industries.tsv` | Mitglieder der großen Indizes und ihre Branchen, 63 feine Gruppen |

Sicherheit heißt überall dasselbe: **belegt** (eine veröffentlichte Zahl zeigt es), **wahrscheinlich** (üblicher
Zusammenhang mit Quelle), **Vermutung** (naheliegend, ohne Quelle). Eine Regel mit „belegt“ oder „wahrscheinlich“ ohne
Quelle lässt der Test `ImpactTablesTest` nicht durch.

Dazu kommen eigene Länderverbindungen aus der Investmentanalyse (`Insights.countries()`, Arten Absatzmarkt und
Zulieferer). Eine Aktie außerhalb der Liste wird über das Branchenwort ihrer Quelle eingeordnet.

### Umsatz und Einkauf nach Land

`exposures.tsv` nennt je Zeile Firma, Land, Anteil, wovon, Zeitraum und Quelle. „Wovon“ ist `Umsatz`, eine Stückzahl (`Autos`)
oder `Einkauf`, bei einzelnen Waren mit Doppelpunkt: `Einkauf: Schuhe`. Nennt ein Bericht nur eine Region, steht sie bei
ihrem größten Land, und der Zeitraum sagt es („2025, ganz Nordamerika“). Von einer Firma steht je Land höchstens eine Zeile für
Verkauf und eine für Einkauf, die mit dem größten Anteil. Eingetragen wird nur, was auf der genannten Seite steht oder sich aus
zwei Zahlen dort ausrechnen lässt; `ImpactTablesTest` prüft Firma, Land, Quelle und dass die Anteile zusammen höchstens das
Ganze ergeben.

**Eigene Werte** sind die Aktien aus Depot und Watchlists; ein Optionsschein zählt als die Aktie dahinter
(`ProductLinks`), Index-Watchlists zählen nicht.

## Umgekehrt: von der Aktie zur Weltlage

`AroundCompany` stellt für eine Firma zusammen, welche laufenden Vorgänge sie treffen, wohin sie zusammen zeigen und wo sie
verkauft und einkauft. Es füllt damit die Schnittstelle `WorldAround.Source` des Aktienüberblicks: die Karte „Weltlage“ und den
Text, aus dem ein Modell Stärken und Schwächen der Firma ableitet (`BriefingDigest`). Berater bekommen dieselbe Antwort über
`world_impact` mit `stock`, auf der Kugel über `world_show` mit `share`. Belegte Wirkungen zählen dreifach, wahrscheinliche
doppelt, Vermutungen einfach; erst wenn eine Seite doppelt so schwer wiegt, heißt es Rückenwind oder Gegenwind, sonst „Gemischt“.

## Schon eingepreist?

`CaseMoves` misst ab dem letzten Schlusskurs vor dem Beginn des Vorgangs und stellt die Aktie neben ihre Branche und
ihren Markt. „Schon gestiegen“ oder „schon gefallen“ heißt: Der Abstand zum Markt ist größer als das, was die Aktie in
dieser Zeit ohnehin schwankt. Ob der Vorgang die Ursache ist, kann niemand sicher sagen, und das steht auch so da.
Die Kurse sind die gemeinsamen Tageskurse (`DailyHistory`); für eigene Werte außerhalb der Indizes werden sie geholt.

## Was ansteht

Unter dem Namen des Vorgangs steht sein nächster Termin, im Tooltip die folgenden; ein Klick öffnet den Ereigniskalender dort.
Rechts schließt „Was ansteht“ die Begründung ab, jeder Termin mit einem Satz und seiner Quelle. Woher die Termine kommen,
steht in [Weltlage](weltlage.md#politik-kalender-2026-12-30).

## Werkzeuge der Berater

- `world_cases`: laufende Vorgänge, wahlweise nach Thema, Ort oder nur die mit eigenen Werten, je mit dem nächsten Termin; mit
  `case` der Verlauf.
- `world_impact`: mit `case` die ganze Kette samt Kursen und den Terminen voraus, mit `assume` die andere Annahme; mit `stock`
  der Rückweg.

## Demo-Modus

`DemoWorld` (Demo-Adapter) erfindet Meldungen aus drei Wochen und Umsatzanteile der Demo-Firmen. Jede Überschrift
beginnt mit „Demo:“. `DemoWorldTest` prüft, dass jede davon zu einem Vorgang gehört.

## Grenzen

- Es zählen nur Überschriften. Ein Thema, dessen Wörter in `topics.txt` fehlen, bildet keinen Vorgang.
- Die Regeln zeigen übliche Zusammenhänge, keine Vorhersage. Umsatzanteile gibt es nur, wo eine Quelle sie nennt.
