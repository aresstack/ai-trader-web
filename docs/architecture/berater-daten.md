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
- Ein Schein oder Zertifikat kommt mit seinen Bedingungen und dem Kurs des Basiswerts (`ProductLinks`, `ProductState`), eine
  Aktie mit den Scheinen darauf, die im Programm schon vorkamen.

Mehrere Werte werden gleichzeitig gelesen. Wer nach 25 Sekunden nicht geantwortet hat, wird genannt, die anderen kommen
trotzdem. Ohne Verbindung steht dort der letzte gespeicherte Schlusskurs mit seinem Tag.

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
