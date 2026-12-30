# US-Marktdaten für die Berater

Die Berater sollen über US-Werte Bescheid wissen, ohne dass ein Fenster offen sein muss: Was wurde gemeldet,
was hat das Unternehmen selbst bei der Börsenaufsicht eingereicht, wie stehen die Zinsen, was steht in dem
Artikel hinter einer Überschrift. Dieses Dokument beschreibt, woher das kommt, was es kostet und wie ein
Anbieter gegen einen anderen getauscht wird. Handelsregeln gehören nicht dazu.

## Was ein Berater fragen kann

| Werkzeug | Liefert | Quelle |
| --- | --- | --- |
| `data_sources` | Liste der Quellen mit Bedingungen und ob sie gerade bereit sind | alle |
| `data_news` | Meldungen zu einem US-Symbol oder zur allgemeinen Lage, je Quelle mit Stand | GDELT, Marketaux, Finnhub |
| `data_filings` | Pflichtmeldungen des Unternehmens (8-K, 10-Q, 10-K) mit Zeit und Link | SEC EDGAR |
| `data_company`, `data_analysts` | Geschäftszahlen und Analystenbewertungen jeder Aktie, siehe [Unternehmensdaten](unternehmensdaten.md) | SEC EDGAR, Informer, Finnhub |
| `data_rates` | Renditen der US-Staatsanleihen je Laufzeit, effektiver Leitzins mit Zielband, SOFR | US-Finanzministerium, New York Fed |
| `data_article` | Text eines einzelnen Artikels; bei einem SEC-Link der Meldungstext samt Pressemitteilung | Argos, SEC EDGAR |

Jede Antwort nennt ihre Quelle und sagt ausdrücklich, wenn eine Quelle nichts geliefert hat und warum. Die
Werkzeuge lesen nur; keines berührt eine Order. Sie stehen den Beratern im Programm und einem Assistenten
über den MCP-Zugang gleichermaßen zur Verfügung. Im Demo-Modus antworten sie mit den erfundenen Meldungen
und fragen nichts nach außen.

## Anbieter

| Anbieter | Kosten | Schlüssel | Was er gibt | Grenzen |
| --- | --- | --- | --- | --- |
| GDELT | kostenlos | keiner | Überschrift, Verlag, Link aus Nachrichtenseiten weltweit, drei Monate zurück | kennt keine Börsensymbole: gesucht wird der Firmenname, Treffer sind deshalb „unbestätigt“; eine Abfrage alle fünf Sekunden |
| Marketaux | kostenlos 25 Abfragen am Tag mit je 3 Artikeln, danach 29 $ im Monat (24 $ bei Jahreszahlung) | KeePass-Eintrag „Marketaux“ | Finanznachrichten mit Auszug und gemessener Stimmung je Unternehmen | im kostenlosen Zugang sehr wenig; das Programm fragt die allgemeine Liste höchstens alle drei, ein Unternehmen alle sechs Stunden und zählt die Abfragen des Tages mit |
| Finnhub | kostenloser Zugang für private Nutzung, laut Anbieter 60 Abfragen je Minute | KeePass-Eintrag „Finnhub“ | Nachrichten zu nordamerikanischen Unternehmen mit Kurzfassung, dazu Ergebnisse gegen Schätzungen, Empfehlungen, Zahlentermine | welche Teile der kostenlose Zugang einschließt, zeigt erst ein echter Schlüssel; ein gesperrter Teil fällt allein aus |
| SEC EDGAR | kostenlos | keiner, aber Kontaktangabe | Pflichtmeldungen im Original mit Text | die SEC lehnt Abrufe ohne Kontaktangabe ab („SEC-Kontaktangabe …“ im Nachrichtenfenster) |
| US-Finanzministerium | kostenlos | keiner | tägliche Renditekurve | - |
| Federal Reserve Bank of New York | kostenlos | keiner | effektiver Leitzins, SOFR | die Bank verlangt einen Hinweis bei jeder Wiedergabe; das Werkzeug gibt ihn mit |
| Argos | eigener Dienst | KeePass-Eintrag „Argos“, falls Argos eine Anmeldung verlangt | Text eines einzelnen Artikels | nur frei lesbare Seiten, siehe unten |

Die Schlüssel liegen ausschließlich in KeePass, der Schlüssel jeweils als Passwort des Eintrags
(siehe [zugangsdaten.md](../zugangsdaten.md)). Ohne Eintrag bleibt der Anbieter still und meldet, welcher
Eintrag fehlt. Unter „Nachrichtenquellen …“ steht bei Finnhub und Marketaux ein Schlüsselfeld: Ein dort eingefügter
Schlüssel wird in KeePass gespeichert, und solange keiner da ist, führt ein Link darunter auf die Seite des
Anbieters, auf der man ihn anlegt. Denselben Link zeigen die „Sprachmodelle der Berater“ und der
Finviz-Exportzugang (`demo.ui.fx.ui.KeyPage`). Ein- und ausgeschaltet werden die Anbieter im Nachrichtenfenster unter „Nachrichtenquellen …“;
dort steht auch die Adresse, unter der Argos läuft. Gespeichert wird das in `research/news/context.json`.

Geprüft und nicht verwendet: FRED (die Nutzungsbedingungen untersagen Speichern, Zwischenspeichern und die
Nutzung für maschinelles Lernen; die Zinsen kommen deshalb von den Herausgebern selbst). EODHD (kostenlos
20 Punkte am Tag, eine Nachrichtenabfrage kostet 10; ab 19,99 $ im Monat) ist als späterer bezahlter Anbieter
vorgemerkt, weil es USA und Europa in einem Format liefert.

## Im Nachrichtenfenster

Dieselben Anbieter erscheinen im Nachrichtenfenster als Zusatzquellen neben comdirect. Ist ein US-Index gewählt
(etwa der Dow Jones, erkannt an Art „Index“ und einer ISIN, die mit US beginnt), zeigt das Fenster die
allgemeinen US-Marktnachrichten dieser Anbieter als Nachrichten des Index; comdirect liefert dazu nichts.
Auszug und Stimmung einer Meldung gehen nur an die Berater und werden nicht auf der Platte abgelegt.

## Artikel lesen

`data_article` öffnet einen einzelnen Artikel über Argos, den eigenen Browserdienst
(github.com/aresstack/argos), so wie ein Mensch den Link öffnet. Das Programm spricht dazu das Model Context
Protocol mit der eingetragenen Adresse und ruft dort `web_open` (oder `web_open_url`) auf.

- Vor dem Öffnen wird die `robots.txt` des Verlags gelesen. Schließt sie die Seite aus, wird sie nicht
  geöffnet, und es bleibt bei Überschrift und Link. Ist die `robots.txt` gar nicht zu bekommen, gilt die
  Seite als geschlossen.
- Bezahlschranken und Sperren werden nicht umgangen: zurück kommt, was die Seite frei zeigt.
- Gelesen werden nur öffentliche https-Adressen, nie eine Adresse im eigenen Netz.
- Der Text wird auf 12.000 Zeichen gekürzt und nirgends gespeichert.
- Ein Link auf ein bei der SEC eingereichtes Dokument geht nicht über Argos, sondern direkt an die SEC:
  zurück kommen der Text der Meldung und die beigefügte Pressemitteilung (Anlage 99).

## Einen Anbieter tauschen

Alles hängt an vier Schnittstellen im Kern, die keinen Anbieter kennen:

- `application.news.ExternalNewsPort`: eine Nachrichtenquelle (allgemeine Liste, Liste zu einem Symbol).
- `application.context.CompanyFactsPort`: Kennzahlen zu einem Unternehmen in unabhängigen Teilen.
- `application.context.InterestRatesPort`: ein Herausgeber von Zinsen.
- `application.context.ArticleReader`: liest einen Artikel.

Die Anbieter liegen im Modul `ai-trader-adapter-context` (SEC im Modul `ai-trader-adapter-sec`). Zusammengesteckt
werden sie an einer Stelle, `MarketIntel.install` im Desktop: Dieselben Nachrichtenquellen gehen in das
Nachrichtenfenster (`CombinedNews`) und in `MarketContext`, aus dem die Werkzeuge lesen. Ein neuer Anbieter ist
eine neue Klasse hinter einer der vier Schnittstellen und eine Zeile in dieser Liste; die Berater merken davon
nur den anderen Namen in der Antwort. `MarketContext` hält jede Antwort eine Weile vor (Nachrichten 15 Minuten,
Zinsen und Kennzahlen eine Stunde), damit ein Gespräch ein kleines Tageskontingent nicht aufbraucht.

## Stand der Prüfung

Alle Anbieter sind gegen nachgebaute Antworten im dokumentierten Format getestet. Gegen die echten Dienste ist
noch nichts gelaufen: Aus der Entwicklungsumgebung sind sie nicht erreichbar, und Schlüssel gibt es nur auf dem
Rechner des Nutzers. Am wenigsten gesichert sind das Antwortformat von GDELT und der New York Fed (aus der
Erinnerung an deren Dokumentation, die Seiten ließen sich nicht vollständig lesen), die Dateinamen der
Pressemitteilungen bei der SEC und die Anmeldung an einem Argos, das hinter der zentralen Anmeldung läuft.

Offen: Termine aus dem Ereigniskalender als Werkzeug (bisher über das Kalenderfenster lesbar), Bilanzzahlen
aus den XBRL-Daten der SEC, Stimmungsverlauf aus GDELT, europäische Werte mit eigenen kostenlosen Quellen.
