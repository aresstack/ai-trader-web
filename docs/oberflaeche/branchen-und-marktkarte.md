# Branchen und Marktkarte

Zwei Fenster und zugleich zwei Reiter der Marktübersicht: `SECTORS` („Branchen“) und `MARKET_MAP` („Marktkarte“). Beide
sind beim Öffnen gefüllt. Sie rechnen nicht selbst, sondern lesen den gemeinsamen [Datenstand ganzer Märkte](../architecture/ganze-maerkte.md),
den auch der Screener benutzt. Vorgewählt ist der zuletzt benutzte Markt, beim ersten Mal der, zu dem das Wertpapier im Fokus gehört.

## Branchen

![Branchen](../screenshots/branchen-metal.png)

Das Bild stammt aus dem Demo-Modus mit erfundenen Unternehmen und Kursen.

- **Liste:** oben der ganze Markt, darunter die Branchen, die stärkste des letzten Monats zuerst. Aufgeklappt kommen die
  Teilbranchen und dann die Aktien. „Änderung“ ist die eigene Veränderung, „Zum Markt“ der Abstand zum ganzen Markt in
  Prozentpunkten, jeweils für heute, eine Woche, einen Monat und drei Monate.
- **Rechts die gewählte Branche:** ihr Verlauf neben dem des Markts, der Vergleich über die vier Zeiträume, der passende
  ETF und die stärksten und schwächsten Aktien. Bei einer Aktie stehen dort ihr Chart und der Vergleich mit Teilbranche,
  Branche und Markt.
- **Die Aktie im Fokus gilt.** Wer irgendwo eine Aktie wählt, sieht hier ihre Branche. Bei einem Optionsschein zählt die
  Aktie dahinter. Ein Doppelklick auf eine Aktie in der Liste zeigt sie in allen verknüpften Fenstern.
- **ETF je Branche:** 22 europäische ETFs, für elf Sektoren je einer für die USA und einer für Europa
  (`sector-funds.tsv` im Kern). Ein Klick öffnet den ETF. Kosten stehen dort bewusst nicht, weil sie sich ändern.

## Marktkarte

![Marktkarte](../screenshots/marktkarte-dark.png)

- **Fläche:** Börsenwert, Handelsumsatz oder alle gleich. Was nicht zu haben ist, ist ausgegraut und sagt im Tooltip, warum.
  Fehlt nur bei einzelnen Firmen der Börsenwert, wird ihre Kachel nach dem Umsatz geschätzt, und die Vorschau sagt das.
- **Farbe:** die Veränderung über einen Tag, eine Woche, einen Monat oder drei Monate. Unter ⋯ gibt es Orange und Blau für
  alle, die Rot und Grün schlecht unterscheiden.
- **Vorschau** unter der Maus: Chart der letzten drei Monate, Vergleich mit Branche und Markt, Börsenwert, nächste Zahlen.
- **Doppelklick auf eine Kachel** zeigt die Aktie in Chart, Nachrichten und allen anderen verknüpften Fenstern; ein Klick markiert sie
  nur. **Klick auf den Namen einer Branche** holt sie groß heran, ein zweiter Klick
  oder „Ganzer Markt“ führt zurück. Ein Kalenderblatt steht für Quartalszahlen in den nächsten sieben Tagen.

## Regeln der Rechnung

- Eine Gruppe steht für das Geld, das am Anfang in allen ihren Aktien steckte: Große Firmen zählen mehr
  (`MarketFacts.average`). Kennt das Programm weniger als 80 % der Börsenwerte, zählt jede Aktie gleich.
- Alle Zahlen gehören zum selben Handelstag, dem neuesten, den mindestens die Hälfte der Aktien hat. „Schluss gestern“ oder
  die Uhrzeit neben dem Markt sagt, welcher das ist ([Börsentage](../domain/boersentage.md)).
- Geschäftszahlen kommen in die Währung des Kurses, Börsenwerte eines gemischten Markts in Euro. Ohne Wechselkurs bleibt
  die Zahl unbekannt und zählt nicht mit.
- Mehrere Aktiengattungen einer Firma stehen auf einer Kachel, die Firma zählt einmal.
- Eine unbekannte Veränderung ist nicht null: Die Kachel ist schraffiert, in der Liste steht ein Strich.
- Eine Teilbranche mit dem Namen ihrer Branche, oder die einzige darin, sagt nichts Neues. Ihre Aktien stehen direkt in der Branche.

## Aufbau im Code

| Baustein | Aufgabe |
|---|---|
| `SectorTree` (analysis) | Ein Markt, zerlegt in Branchen, Teilbranchen und Aktien, mit Veränderung und Abstand je Zeitraum. |
| `HeatMap`, `HeatMapLayout`, `ColorScale` (analysis) | Größe, Ort und Farbe jeder Kachel, ohne Oberfläche testbar. |
| `SectorFunds` (core) | Welcher ETF zu welcher Branche gehört. |
| `SectorDesk` | Hält den `SectorTree` je Markt aktuell und meldet Änderungen; beide Fenster und das Werkzeug lesen ihn. |
| `SectorsView`, `SectorTable`, `GroupDetail` | Das Fenster „Branchen“. |
| `MapView`, `MapCanvas`, `MapPreview` | Die Marktkarte. |
| `MasterDataTopUp` | Holt im Hintergrund Unternehmensdaten, die für die Größe der Kacheln fehlen, eine Firma nach der anderen. |

`SectorsFeature.install` stellt `SectorDesk` in `context.research()` bereit und meldet das Werkzeug `sector_read` der
Berater an. Es antwortet auch ohne offenes Fenster: ein Markt, eine Branche mit ihrem ETF und ihren stärksten Aktien,
oder eine Aktie neben Teilbranche, Branche und Markt.

## Noch nicht mit einer echten Anmeldung geprüft

- die Börsenwerte europäischer Firmen von den Unternehmensseiten und wie lange es dauert, bis sie für DAX, MDAX und
  Euro Stoxx 50 vollständig sind
- ob comdirect jeden der 22 ETFs unter seiner ISIN findet
- wie schnell der S&P 500 beim allerersten Start gesammelt ist
