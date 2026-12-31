# Je Sache ein Wort

Stand: 2026-12-30. Wer in einem Fenster „Spanne“ liest, soll im nächsten nicht „Spread“ lesen und sich fragen, ob das
etwas anderes ist. Deshalb heißt eine Sache überall gleich: in jedem Fenster, in den Einstellungen, in Meldungen, in
der Trading-Schule und in dem, was die Berater über die Fenster sagen.

`OneWordPerThingTest` liest alle Texte im Quellcode und in der Schule und nennt Datei und Zeile, wenn ein altes Wort
auftaucht. Kommentare, Namen im Code und englische Texte für Entwickler und Modelle zählen nicht.

| So heißt es | So nicht | Wo es trotzdem steht |
|---|---|---|
| **Wertpapier** | Instrument | Suchwörter; die Instrumente der Börsenmusik |
| **Name** (die Spalte, die sagt, um welches Papier es geht, neben WKN und ISIN) | Instrument, Wert | „Aktie“, „Produkt“ und „Unternehmen“, wo eine Liste nichts anderes enthält; „Wert“ als Spalte ist immer Geld |
| **Spanne** (Abstand zwischen Geld und Brief) | Spread | Suchwörter, im Lexikon unter „auch“ |
| **Gewinnschwelle**, **Rest-Gewinnschwelle** | Break-even | Suchwörter, im Lexikon unter „auch“ |
| **Stopp**, **Stopps** (der Kurs, bei dem du aussteigst, und sein Feld) | Stop | Name der Orderart, siehe unten |
| **Rücktest** (eine Regel an alten Kursen durchrechnen) | Rückrechnung, Backtest | im Lexikon unter „auch“ |
| **Rücklauf** (der Kurs kommt nach einem Ausbruch noch einmal zum alten Niveau zurück) | Rücktest | |
| **Preisliste** (was die Bank für eine Order nimmt) | Gebührentarif, Preisverzeichnis | „Preis- und Leistungsverzeichnis“ als Name der Quelle |
| **Anmelden** (bei comdirect, damit Kurse, Depot und Orders kommen) | Verbinden, mit dem Broker verbinden | Suchwort; „Verbindung trennen“ und „Nicht verbunden“, wo es um die Leitung geht |
| **Order** (die eigene und die anderer Leute im Orderbuch) | Auftrag | Aufträge eines Unternehmens; Suchwort für das Fenster „Orders“ |
| **Volumen** (Stücke, die an einem Tag gehandelt werden) | Umsatz | „Umsatz“ ist, was ein Unternehmen einnimmt; „Umsätze“ sind die einzelnen Geschäfte an der Börse |
| **Fenster** | Panel | |
| **Vorlage** (Aussehen eines Charts unter einem Namen) | Indikatorprofil | Suchwort |
| **Suche** (nach Optionsscheinen und Zertifikaten) | Finder | Suchwort für die Einstellungen |
| **comdirect** (woher Firmendaten und Suchtreffer kommen) | Informer | „Comdirect Informer“ als Name der Quelle |

Orderarten heißen so, wie jede Bank sie nennt: **Stop**, **Stop-Limit**, **Trailing-Stop**, **OCO (Limit oder Stopp)**.
Zusammengesetzt heißt es „Stop-Order“, aber „am Stopp“, „Anfangs-Stopp“ und „Folge-Stopp“.

Diese Wörter bleiben, wie sie sind: Basiswert, Basispreis, Handelsplatz, Übungskonto, Alarm, Perspektive,
Zeitebene, Echtzeit. **Entfernen** nimmt etwas aus einer Liste, **Löschen** wirft es weg.

## Ein Wort ändern

1. Den Text ändern, dazu das Lexikon: der neue Name in `term`, der alte in `also`. Dann findet man es weiter unter
   beiden Namen.
2. Heißt so auch eine Einstellung oder ein Knopf, zeigt die Schule vielleicht darauf (`target`, `setting`).
   `LessonsFitTheProgramTest` nennt die Stellen. Damit Berater und alte Gespräche weiter zurechtkommen, versteht
   `Setting.instrument` neben „Wertpapier“ auch noch „Instrument“.
3. Das alte Wort in `OneWordPerThingTest.WORDS` eintragen und die Tabelle hier ergänzen.

Hat ein altes Wort irgendwo doch seinen Platz, steht diese eine Stelle in `OneWordPerThingTest.ALLOWED`.
