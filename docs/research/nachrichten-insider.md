# Internationale Nachrichten (S9) und Insidergeschäfte (S12)

Stand 22.12.2026. Beide Bausteine sind Zusatzinformationen neben comdirect. Fällt einer aus,
laufen die comdirect-Nachrichten und alle übrigen Fenster unverändert weiter.

## Bedienung

- **Nachrichten** (Menü „Fenster öffnen“ → „Nachrichten“): neuer Filter „Alle“, „Zusätzlich über
  Finviz“, „comdirect“ links in der Filterzeile, neue Spalte „Herkunft“. Ein Artikel, den nur die
  Zusatzquelle führt, zeigt beim Anklicken seine Nachweise mit Link; der Link öffnet den Artikel
  beim Herausgeber im Browser. Ist „Nur Nachrichten zum ausgewählten Instrument“ aktiv, lassen sich
  Branchen- und Marktmeldungen über zwei Schalter rechts getrennt zuschalten.
  Fenstermenü: „Finviz-Marktnachrichten aus der Zwischenablage einfügen“, „Finviz-Nachrichten zu
  SYMBOL … einfügen“, „Finviz-Seite im Browser öffnen“, „US-Symbol zuordnen …“, „Abgleich mit
  Finviz anzeigen …“.
- **Insidergeschäfte** (Menü „Fenster öffnen“ → „Insidergeschäfte“, außerdem Abschnitt im Fenster
  „Aktienüberblick“): Meldungen zur ausgewählten Aktie, lädt von selbst. Zeitraum 30 Tage, 90 Tage,
  1 Jahr, Alle. Doppelklick auf eine Zeile öffnet die Originalmeldung. Fenstermenü:
  „Finviz-Insider-Tabelle aus der Zwischenablage einfügen“, „US-Symbol zuordnen …“,
  „SEC-Kontaktangabe …“.

## Zugriffswege

| Baustein | Weg | Art | Stand der Prüfung |
|---|---|---|---|
| S12 Insider | SEC EDGAR: Symbolliste, Meldungsverzeichnis des Unternehmens, XML der Forms 4, 4/A, 144, 144/A der letzten 365 Tage (höchstens 40 neue Meldungen je Abruf, höchstens 4 Anfragen je Sekunde) | automatischer Abruf | Format mit synthetischen Meldungen im Aufbau der öffentlichen Formulare getestet; Abruf gegen sec.gov aus der Entwicklungsumgebung nicht möglich, **am echten Zugang unverifiziert**. Form 144 ist der unsicherste Teil. |
| S12 Insider | Finviz-Insider-Tabelle im Browser kopieren und einfügen | Tabellenimport | Spalten werden nach Überschrift gesucht; echte Seite unverifiziert |
| S9 Nachrichten | RSS-Feeds öffentlicher Stellen (Federal Reserve, EZB, SEC-Pressemitteilungen), von Haus aus eingeschaltet | automatischer Abruf ohne Abonnement, alle zehn Minuten bei offenem Fenster | Aufbau der echten Feeds von Federal Reserve und EZB am 22.12.2026 geprüft (RSS 2.0, Zeitangaben nach RFC 822); der SEC-Feed verlangt die Kontaktangabe und war ohne sie nicht abrufbar |
| S9 Nachrichten | RSS-Feeds von PR Newswire (Unternehmensmitteilungen), von Haus aus ausgeschaltet | automatischer Abruf nach Einschalten | Aufbau des echten Feeds geprüft; die allgemeinen Nutzungsbedingungen des Anbieters sind nicht abschließend geprüft, deshalb entscheidet der Nutzer |
| S9 Nachrichten | Eigene Feed-Adressen (nur https; mit `{symbol}` je Unternehmen) | automatischer Abruf | Verantwortung für die Bedingungen des Anbieters liegt beim Nutzer |
| S9 Nachrichten | SEC-Pflichtmeldungen des ausgewählten Unternehmens (8-K, 6-K, 10-Q, 10-K, 20-F, 40-F der letzten 120 Tage) aus dem Meldungsverzeichnis | automatischer Abruf, braucht das US-Symbol | gegen ein echtes Meldungsverzeichnis von data.sec.gov geprüft; die Symbolliste auf www.sec.gov verlangt die Kontaktangabe |
| S9 Nachrichten | Finviz-Nachrichtenexport (Elite, „API and Exports“) | automatischer Abruf, nur mit Exportzugang | Adresse und Spalten **unverifiziert**; Spalten werden nach Namen gesucht (Title, Source, Date, Url, Category) |
| S9 Nachrichten | Finviz-Nachrichtenliste im Browser kopieren und einfügen (Zwischenablage mit Links) | Tabellenimport | echte Seite unverifiziert |
| S9 Nachrichten | Programmgesteuertes Auslesen der kostenlosen Finviz-Webseite | **nicht umgesetzt** | Wie beim Screener: Die kostenlose Seite wird vom Trader nie selbst abgerufen. Ein Test stellt das sicher. |

Ohne Finviz-Exportzugang arbeitet S9 also über die kopierte Liste. Die übernommene Liste bleibt
als letzter gültiger Stand gespeichert und wird nach fünf Minuten als solcher gekennzeichnet.
Keine Echtzeitkennzeichnung: Finviz ist eine verzögerte Quelle.

Die SEC bittet automatische Abrufer um eine Kontaktangabe im Abruf. Sie wird auf der Seite „Zugänge“
der Einstellungen eingetragen (das Insider-Fenster führt mit „SEC-Kontaktangabe …“ dorthin), nur lokal
gespeichert und nur an sec.gov gesendet. Ohne sie lehnt die SEC Meldungstexte und Insidergeschäfte ab;
das Fenster sagt das dann.

### Automatische Quellen ohne Abonnement

Menü des Nachrichtenfensters → „Feeds wählen …“ zeigt die mitgelieferten Feeds mit dem, was über ihre
Nutzungsbedingungen bekannt ist, und nimmt eigene Adressen auf. Ob sie liefern, steht im
[Fenster „Datenquellen“](../architecture/datenquellen.md). Übernommen werden nur Überschrift, Zeit und Link;
der Artikel öffnet beim Herausgeber. Je Anbieter gibt es höchstens einen Abruf pro Sekunde, jede Liste wird
frühestens nach zehn Minuten erneut gelesen. Ein nicht lesbarer Feed verdeckt die anderen nicht und wird im
„Abgleich der Quellen“ genannt. Die kostenlose Finviz-Seite bleibt ausgenommen: Sie wird nicht automatisch
gelesen, die kopierte Liste bleibt dafür der Weg.

Deutschsprachige Feeds (seit 2026-12-28, von Haus aus eingeschaltet): Deutsche Bundesbank (Pressenotizen, Themen,
Monats- und Geschäftsberichte) und Statistisches Bundesamt (Pressemitteilungen). Beide Stellen bieten die Feeds
auf ihren Seiten zum Abonnieren an; Destatis erlaubt die Wiedergabe mit Quellennachweis. Nicht aufgenommen: EQS News
(Ad-hoc-Mitteilungen; laut Impressum nur persönlicher Gebrauch, Speichern nur mit schriftlicher Zustimmung),
tagesschau.de und BaFin (Feed-Seiten und Bedingungen waren am 2026-12-28 nicht abrufbar, also ungeprüft).

Geprüft und nicht aufgenommen: Nasdaq (die frühere RSS-Seite führt keine Feeds mehr), GlobeNewswire (keine
öffentlich auffindbare Feed-Liste mit Bedingungen), Yahoo Finance (Bedingungen für automatischen Abruf unklar).
Solche Adressen kann der Nutzer selbst als eigenen Feed eintragen.

## Datenfelder: comdirect und Finviz

| Feld | comdirect (Web-ProTrader `newsItems`) | Finviz | Im Trader |
|---|---|---|---|
| Titel | ja | ja, Originaltitel | Originaltitel unverändert |
| Zeit | Änderungs- bzw. Erstellzeit | Datum und Uhrzeit in New Yorker Zeit, bei älteren Marktmeldungen nur der Tag | ohne Uhrzeit wird keine erfunden; Zeile zeigt nur den Tag |
| Quelle/Verlag | Agenturkürzel (`sourceId`) | Verlag je Meldung (Unternehmensseite) bzw. aus der Link-Adresse | Spalte „Quelle“ |
| Sprache | nicht geliefert | Englisch | gespeichert |
| Link zum Original | nein, Text über den Broker | ja | Artikel öffnet beim Herausgeber |
| Artikeltext | ja | nein | Text nur für comdirect-Meldungen |
| Instrumentbezug | Broker-Instrument-IDs | Tickersymbol | über die Symbolzuordnung |
| Nachricht oder Blog | nicht unterschieden | getrennte Listen | Kennzeichen „Blog“ |
| Erste Beobachtung | – | – | vom Trader je Artikel gespeichert |
| Insidermeldungen | nicht vorhanden | Tabelle je Aktie | Original von der SEC, Finviz als Tabellenimport |

Zusatznutzen von Finviz gegenüber comdirect: englischsprachige Verlagsartikel mit Link, Blogs,
Unternehmenszuordnung für US-Aktien. Der Abgleich läuft über Adressen und Titel im gemeinsamen
Zeitfenster. comdirect liefert überwiegend deutsche Agenturmeldungen; ein englischer Artikel zum
selben Ereignis gilt in diesem Sinn als zusätzlich.

## Regeln, die der Code durchsetzt

- Gleiche Original-Adresse nach Entfernen reiner Trackingparameter: ein Artikel.
- Gleicher Titel und Zeit innerhalb von zwei Stunden: dieselbe Agenturmeldung, ein Eintrag mit
  allen Quellen.
- Ähnliche Titel verschiedener Verlage innerhalb von zwölf Stunden: gebündelt unter dem frühesten
  Bericht, jede Quelle bleibt mit Link abrufbar. Berichte desselben Verlags werden nie gebündelt,
  Updates bleiben sichtbar.
- „Zusätzlich“ heißt ein Artikel nur, wenn comdirect geladen wurde und sein Bestand die Zeit des
  Artikels abdeckt. Sonst „Abgleich unvollständig“, gezählt wird dann nichts als zusätzlich.
- Leere oder fehlgeschlagene Abrufe ersetzen nie den letzten gültigen Stand; die Statuszeile warnt.
- Unternehmensmeldungen gibt es nur mit zugeordnetem US-Symbol. Aus dem Kurzsymbol des Brokers
  wird nichts geraten. Vorschläge über den Firmennamen in der SEC-Symbolliste (nur bei US-ISIN und
  eindeutigem Namen) sind als unbestätigt markiert, die Meldungen dazu als „Zuordnung unsicher“.
- Insider: Kauf, Verkauf, geplanter Verkauf, Optionsausübung, Zuteilung, sonstiger Vorgang,
  unbekannter Code. Ein geplanter Verkauf zählt nicht als Ausführung, eine Optionsausübung nicht
  als Kauf. Gezählt werden Personen, nicht Zeilen. Korrekturmeldungen werden Versionen der
  ursprünglichen Zeile. Eine Meldung zählt erst ab ihrer Veröffentlichung. Keine Bewertung als
  bullisch oder bärisch.

## Abnahmenachweis (synthetische Daten)

| Test | Nachweis |
|---|---|
| T06 | `NewsMergerTest.sameArticleThroughTwoSourcesAppearsOnceWithBothProofs`, `NewsSourcesInteractionTest` (Fenster) |
| T07 | `NewsMergerTest.comdirectOutageProducesNoExclusiveArticles`, `…anEmptyComdirectAnswerIsNoProofOfExclusivityEither`, `…outageOfTheAdditionalSourceLeavesComdirectUntouchedAndClaimsNothing`, `NewsSourcesInteractionTest` |
| T12 | `InsiderLedgerTest.twoPurchasesOfOnePersonAnExerciseAndAPlannedSaleGiveOneBuyerAndNoSale`, `SecReportsTest.readsPurchasesExerciseAndProposedSaleFromTheOriginalForms`, `FinvizInsiderTableTest`, `InsiderViewInteractionTest` |
| T13 | `InsiderLedgerTest.aReportPublishedThreeDaysLaterIsMissingOnTheTransactionDay` |
| T14 | `CombinedNewsTest.failingSourceLeavesTheBrokerHeadlinesUntouched`, `NewsSourcesInteractionTest`, `InsiderViewInteractionTest`; zusätzlich fängt `ResearchAssembly` einen Startfehler des Pakets ab |

## Offene Datenlücken

- Branchenmeldungen: Finviz ordnet Nachrichten keiner Branche zu. Der Schalter ist vorhanden und
  zeigt Meldungen, sobald eine Quelle Branchenbezüge liefert.
- Der Quellenfilter des Nachrichtenfensters wird noch nicht mit dem Arbeitsbereich gespeichert.
- Korrekturen sind nur über die SEC erkennbar (Form 4/A mit Einreichungstag des Originals), nicht
  aus der Finviz-Tabelle.
- Insidermeldungen nach deutschem Recht (Directors' Dealings) sind nicht angebunden.
- Beobachtungen im Handelsplan: Das Fenster „Handelsplan“ übernimmt Nachricht und Insidermeldung
  mit Quelle und Datenstand (`PlanObservationSources`, Paket Oberfläche); es liest dafür die Dienste
  über `context.research()`.

## Aufbau im Code

| Ort | Inhalt |
|---|---|
| core `domain/news`, `application/news` | Artikel, Nachweise, `NewsMerger`, `CombinedNews`, `NewsViewFilter`, `SymbolLookup` |
| core `domain/insider`, `application/insider` | Meldezeile, `InsiderLedger` (Versionen, Blick „bekannt am“), `InsiderTrades` |
| `ai-trader-adapter-finviz` `news`, `insider` | kopierte Listen und Nachrichtenexport lesen |
| `ai-trader-adapter-feeds` | RSS- und Atom-Leser, mitgelieferte Feed-Liste, `FeedNews` |
| `ai-trader-adapter-sec` | EDGAR-Abruf und Formularleser, Symbolvorschlag über den Firmennamen |
| desktop `research/news` | `NewsFeature`, Insider-Fenster, Nachweisbereich, lokale Ablage unter `~/.ai-trader/research/news/` |
| desktop `LiveNewsView` | Quellenfilter, Spalte „Herkunft“, Menüeinträge |
