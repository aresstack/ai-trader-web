# Berater lesen Daten ohne Fenster

Stand: 2026-12-30. Wie ein Berater ein Fenster bedient und etwas zeigt, steht in
[Berater zeigen im Programm](berater-praesentation.md). Hier geht es um Fragen, für die er kein Fenster braucht.

## Warum eigene Werkzeuge

Ein Fenster zeigt, was der Nutzer gerade eingestellt hat. Fragt er „Was kostet SAP?“ oder „Wie weit ist mein Schein vom
Basispreis weg?“, müsste der Berater dafür Fenster öffnen, umstellen und wieder ablesen. Ein Datenwerkzeug fragt stattdessen
denselben Dienst wie das Fenster und antwortet in Klartext. Es ändert nichts am Bildschirm und schickt nie eine Order.

## Kurse: `market_quote(securities)`

Bis zu zehn Namen, WKN, ISIN, US-Symbole, Indizes oder Währungspaare in einem Aufruf, durch Komma getrennt. Je Wert:

- Kurs mit Handelsplatz, Uhrzeit und Alter (Echtzeit, verzögert, Tagesschluss), Veränderung zum Vortag, Geld und Brief mit
  Spanne, Tagesspanne, gehandelte Stück. Eine US-Aktie kommt mit ihrem Heimatkurs in Dollar und dem Kurs an dem Platz, an dem
  der Nutzer handelt.
- Entwicklung über Woche, Monat, Quartal, Halbjahr und Jahr, 52-Wochen-Spanne mit Abstand zum Hoch, Lage zum 50- und
  200-Tage-Schnitt, üblicher Tagesschritt. Bis drei Werte wird die Kursreihe dafür nachgeladen, darüber zählt, was
  `DailyHistory` schon hat.
- Ein Schein oder Zertifikat kommt mit seinen Bedingungen, dem Kurs des Basiswerts (`ProductLinks`, `ProductState`) und dem
  Satz, wie weit der Basiswert noch laufen muss und was ein Tag kostet (`ProductSituations`, `ProductText`). Eine Aktie kommt
  mit den Scheinen darauf, die im Programm schon vorkamen.

Mehrere Werte werden gleichzeitig gelesen. Wer nach 25 Sekunden nicht geantwortet hat, wird genannt, die anderen kommen
trotzdem. Ohne Verbindung steht dort der letzte gespeicherte Schlusskurs mit seinem Tag.

## Handelsplätze: `venue_compare`, `venue_book`, `venue_trades`

Dieselben Rechnungen und Sätze wie in den Fenstern „Börsenplätze“, „Markttiefe“ und „Time & Sales“
([Kurse und Börsenplätze](../oberflaeche/kurse-und-boersenplaetze.md)), für die Frage „Wo kaufe ich das jetzt?“ mitten im
Gespräch. Alle drei sind ein Thema (`venue`) und schicken nie eine Order.

- **`venue_compare(security, side, pieces, amount)`** sagt, wo ein Kauf gerade am wenigsten kostet oder ein Verkauf am meisten
  bringt, mit Gebühr und in Euro, und nennt alle Plätze: Betrag, Kurs mit Alter, Spanne, Stückzahl zu diesem Kurs, wie lange
  geöffnet ist oder was im Weg steht. Verglichen wird mit dem Platz, den der Nutzer eingestellt hat.
- **`venue_book(security, venue, side, pieces, amount)`** liest das Orderbuch: bester Geld- und Briefkurs, wer überwiegt, was die
  eigene Order im Schnitt kosten würde, auffällig große Orders mit ihrem Abstand, alle Preise.
- **`venue_trades(security, venue, period)`** liest die einzelnen Umsätze: die Summe der letzten Minuten und des Tages, wer es eilig
  hatte, ob mehr gehandelt wird als üblich, und die auffällig großen Umsätze.

Ohne `pieces` und `amount` gilt, womit auch die Fenster anfangen (`UsualOrder`): beim Verkauf der Bestand im Depot, sonst was der
Nutzer dort zuletzt eingestellt hat, sonst sein üblicher Einsatz. Die Antwort sagt dazu, woher der Betrag kommt.

Ohne `venue` geht es bei einer Aktie an die Heimatbörse, denn dort wird am meisten gehandelt. Hat sie geschlossen, zählt für das
Orderbuch der Platz des Nutzers. Ein Schein hat kein Orderbuch: Dann stehen Geld und Brief des Emittenten da, ob er gerade
Kurse stellt und was Kauf und sofortiger Verkauf kosten würden. Darunter nennt die Antwort den Aufruf für die Aktie dahinter, weil
dort der Handel stattfindet.

Ein Platz, der nicht antwortet, hält die Antwort höchstens sechs Sekunden auf.

## Nachrichten: `data_news`, `data_article`

Alle Berater lesen den Bestand, den auch das Fenster „Nachrichten“ zeigt, und fragen dafür keine Quelle. Ohne Angaben kommt, was
der Nutzer gerade vor sich hat, samt Auswahl, Filter und offener Meldung. `isin`, `search`, `from` und `to` gehen durch alles, was in
90 Tagen gespeichert wurde. `data_article` gibt den Text zu einer Meldung oder sagt, warum es keinen gibt. Näheres in
[Ein Bestand für alle Nachrichten](nachrichten-bestand.md).

## Termine: `calendar_events(from, to, show, security, place, industry)`

Was der [Ereigniskalender](../trading-system/packages/s8-ereigniskalender.md) weiß, in deutscher Zeit: Quartalszahlen,
Notenbanken, Konjunktur, Dividenden, Hauptversammlungen, Splits, Börsengänge, Verfall und geschlossene Börsen. `show` wählt
wie die Auswahl im Fenster (Wichtiges, Meine Werte, Weitere Firmentermine, Alles und so weiter), Vorgabe ist Wichtiges der nächsten Woche. Bis vier Termine kommen mit Zahlen und dem, was sie bedeuten. Mit
`security` steht dort, was dem Wert bevorsteht, bei einem Schein auch sein letzter Tag und die Zahlen der Firma dahinter.
`place` und `industry` grenzen auf ein Land, eine Region oder eine Branche ein („Welche Halbleiterfirmen berichten im Januar?“); ohne
`show` sind es mit einer Branche alle Quartalszahlen daraus. Am Fenster ändert das nichts.
Weiß der Kalender nichts, sagt die Antwort, dass das keine Entwarnung ist.

## Frühere Quartalszahlen: `earnings_history(security)`

Was die letzten acht Berichte einer Firma mit ihrem Kurs gemacht haben: Erwartung, Ergebnis und Bewegung nach jedem Bericht,
die übliche Bewegung („meist um 6 %, zuletzt um −9 %“) und der nächste Termin. Bei einem Schein sind es die Zahlen der Firma
dahinter. Dieselbe Rechnung steht im Ereigniskalender neben jedem Bericht (`EarningsHistory`). Fehlen die Tageskurse, etwa vor
der Anmeldung, sagt die Antwort das.

## Depot und Orders: `depot_read(part)`

Das echte Depot bei der Bank, nur lesend: Positionen mit Einstand, Kurs, Wert und Ergebnis wie im Depotfenster
(`ValueAccountPositions`), ein Schein mit dem Satz, was er noch braucht, dazu Guthaben, offene Orders und was heute ausgeführt
wurde. Die Depotnummer steht in keiner Antwort. Hat der Nutzer gerade sein Übungskonto gewählt, liest das Werkzeug trotzdem
das Depot der Bank; das Übungskonto hat mit `practice_read` ein eigenes Werkzeug.

## Handelspläne: `plan_list`, `plan_read`, `plan_write`

Berater und Nutzer füllen einen Plan zusammen aus. Das Fenster Handelsplan zeigt ihn sofort, jede Änderung ist eine neue
Version.

- Kurse sind immer die der Aktie, auch wenn ein Schein gekauft wird. Nennt jemand den Schein als Wertpapier, wird auf den
  Basiswert geplant.
- Die Stückzahl rechnet `PlanSizing` aus dem aus, was der Nutzer je Handel verlieren will, Gebühren eingerechnet. Für einen
  Schein übersetzt es Einstieg, Stopp und Ziel in Kurse des Scheins, am letzten Tag des Plans mit dem Zeitwert, der dann
  noch da ist. Nennt der Nutzer selbst eine Stückzahl, bleibt sie, und die Antwort sagt, was sie kostet.
- Was schon im Plan steht, wird nur mit Begründung ersetzt. Was sich ändert, steht im Verlauf („Stopp von 97,00 € auf
  98,00 €“).
- Ein Berater kann einen Plan nicht für widerlegt erklären, nicht abschließen, an keine Order hängen und nichts kaufen.

## Welcher Wert ist gemeint? `NamedSecurities`

Erst die Suche des Programms (`MarketOverview.means`, siehe [Instrumentensuche](../domain/instrumentensuche.md)), dann
`SecurityLookup` mit den US-Symbolen und den Namen aus Watchlists und Indizes. Passt ein Name auf mehrere, nennt die Antwort
sie, statt einen zu raten.

## Ein weiteres Datenwerkzeug

- Klasse in `com.aresstack.aitrader.application.tools.data` (Core, ohne JavaFX), angemeldet in
  `demo.ui.fx.assistant.DataTools`. Gehört das Werkzeug zu einem eigenen Feature, meldet dieses es selbst an
  (`ResearchSetup.tools()`).
- `ToolArguments` liest, was Modelle schicken: Zahlen als Text, auch deutsch geschrieben, Tage in Worten, mehrere Einträge in
  einem Text.
- Die Antwort ist deutscher Klartext mit Herkunft und Zeit jeder Zahl. Fehlt etwas, steht dort warum. Höchstens 12.000 Zeichen
  kommen beim Modell an.
- Wo eine Aktie steht, gehört der Schein dazu und umgekehrt (`ProductLinks`).
