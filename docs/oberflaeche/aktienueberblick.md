# Aktienüberblick: ein Wert auf einen Blick

Das Fenster „Aktienüberblick“ (`STOCK_BRIEFING`) beantwortet auf einer Seite, was ein Privatanleger zu einem fremden
Wert wissen will. Wer nur die fetten Zeilen liest, kennt das Wichtigste.

## Was wo steht

| Karte | Frage | Zahlen kommen aus |
| --- | --- | --- |
| Kopf | Was macht die Firma, was kostet sie, wie lief der Tag? | Kurs, `companies.tsv`, gespeicherte Tageskurse |
| Zustand des Produkts | nur beim Schein: Restzeit, Zeitwert, „was wäre, wenn“ | `ProductView`, siehe [Schein und Basiswert](../architecture/schein-und-basiswert.md) |
| Inhalt und Kosten | nur beim ETF | Stammdaten der Fonds |
| Warum bewegt sie sich? | allein, mit der Branche oder mit dem Markt, und der Anlass | Tageskurse, Kalender, Analysten, Nachrichten |
| Gewinner und Verlierer, Zusammensetzung | nur beim Index | Indexmitglieder und ihre Tageskurse |
| Teuer oder günstig? | gegenüber früher und gegenüber ähnlichen Firmen | Geschäftszahlen und Tageskurse |
| Läuft das Geschäft? | Umsatz, Gewinn, Marge, Schulden über fünf Jahre, darunter das letzte Quartal gegenüber demselben im Vorjahr; läuft es anders als die Jahre davor, sagt das auch die Antwort | [Unternehmensdaten](../research/unternehmensdaten.md) |
| Was steht an? | nächste Zahlen, Dividende, Hauptversammlung, der letzte Bericht in Worten, Reaktion des Kurses auf die letzten acht | Terminkalender (`UpcomingEvents`, `EarningsHistory`) |
| Was sagen andere? | Empfehlungen, Kursziele, Insider | Analysten, Insidermeldungen |
| Nachrichten | die fünf wichtigsten, Listen und Doppeltes zuletzt | [Nachrichtenbestand](../architecture/nachrichten-bestand.md) (`SecurityNews`), derselbe wie im Nachrichtenfenster |
| Weltlage | Welche laufenden Vorgänge treffen sie, und wo verkauft sie? Ein Klick öffnet den Vorgang auf der Weltkugel | [Wirkungskette](../architecture/wirkungskette.md) (`WorldAround`) |
| Stärken und Schwächen | je drei, aus Zahlen berechnet; auf Knopfdruck vom Berater mit Belegen | alles davor, `BackgroundModel` |
| Ähnliche Werte | Firmen derselben Branche | `companies.tsv`, Tageskurse |
| Meine Position | Stücke, Scheine auf dieselbe Aktie, zum Schein auch die Aktie, je Konto eine eigene Zeile; Alarme | `PositionWatch.follow(security, …)`, `AlertDesk` |
| Notizen | eigene und die der Berater | `SecurityNotes` |

Beim Schein erzählen die Karten die Geschichte der Aktie dahinter. Solange der Basiswert nicht bekannt ist, stehen nur
Produkt, Position und Notizen da. Beim Index gibt es keine Bewertung und keine Analysten, dafür sagt „Warum bewegt er
sich?“, welche Branchen ihn ziehen.

## Wie die Seite geladen wird

- `StockBriefings` lädt je Wert einzelne Teile (`BriefingFacts.Part`), höchstens einmal für alle Fenster, und erneuert
  sie nach ihrem Alter. Gespeichertes erscheint sofort, jede Karte füllt sich für sich.
- `StockBriefing` rechnet aus den Teilen die Antworten. Alles darin ist reine Logik in `application.briefing` und ohne
  Oberfläche getestet. Eine Antwort, die sich nicht belegen lässt, wird nicht geraten: „Kein Anlass gefunden“ ist eine
  richtige Antwort.
- Eine Karte ohne Antwort schrumpft auf eine graue Zeile mit dem Grund im Tooltip. Fällt eine Quelle aus, bleibt der
  letzte Stand mit einem Warnzeichen stehen.
- `BriefingFacts.PRICES` sind immer die Kurse der Heimatbörse, auch wenn der Nutzer auf Tradegate schaut. Gezeigt
  werden Spanne, Kursziele und ähnliche Werte in der Währung des Kurses im Kopf, `PageCurrency` rechnet um. Nur die
  Geschäftszahlen behalten die Währung, in der die Firma berichtet. Für KGV, KUV und Dividendenrendite rechnet
  `SharePrices` den Kurs in diese Währung um, frühere Jahre zum Wechselkurs vom Ende des Geschäftsjahrs.
- Fremdsprachige Überschriften kommen über `NewsInGerman` auf Deutsch, wie im Nachrichtenfenster.
- „1 Tag“ ist der laufende Handelstag des Handelsplatzes, vor der Eröffnung und am Wochenende der letzte (`DayWindow`,
  wie im Chart).

## Eine Karte ergänzen

1. Eintrag in `BriefingCard` mit Überschrift und den Arten von Wertpapieren, zu denen die Frage passt. Die Stelle in der
   Liste ist der Platz, den ein neuer Nutzer sieht.
2. Die Antwort in `StockBriefing` oder einer eigenen Klasse in `application.briefing` berechnen und testen.
3. Eine Unterklasse von `Card` in `demo.ui.fx.research.briefing`: `parts()` nennt, worauf sie wartet, `fill()` gibt die
   Antwort zurück, `usualHeight()` ihre übliche Höhe, nach der die Spalten verteilt werden. Braucht eine Karte
   eine bestimmte Breite, etwa für eine Tabelle, sagt sie das mit `leastWidth()`: Die Seite nimmt dann weniger Spalten.
4. In `BriefingPanel.card()` eintragen.

## Was gespeichert wird

`~/.aitrader/research/briefing/`: Reihenfolge und ausgeblendete Karten, der Zeitraum der kleinen Kurve, Notizen und vom
Berater geschriebene Stärken und Schwächen. Nachrichten liegen nur im gemeinsamen Bestand.

## Kurzbeschreibungen der Firmen

`companies.tsv` in `ai-trader-core` enthält für 1.825 Firmen einen deutschen Satz und die Branche. Eine Zeile besteht aus
ISIN, Name, Branche und Satz, getrennt durch Tabulatoren. Fehlt eine Firma, übernimmt die Seite das Porträt des Anbieters.
