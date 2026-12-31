# Datenquellen: wer liefert, wer nicht und warum

Stand: 2026-12-30. Das Programm liest Daten von rund zwanzig Anbietern außerhalb: comdirect, die US-Börsenaufsicht,
Nachrichtendienste, Notenbanken, Kalender. Ein Verzeichnis im Programm weiß zu jedem, ob er gerade wirklich liefert. Daraus
speisen sich das Fenster „Datenquellen“, die Seite [„Zugänge“](../zugangsdaten.md), das Protokoll und das Werkzeug
`data_sources` der Berater. Alle vier sagen dasselbe in denselben Worten.

## Das Fenster „Datenquellen“

☰ → Fenster öffnen → Analyse und Nachrichten → Datenquellen, oder „Datenquellen öffnen“ im Menü des Nachrichtenfensters. Eine Zeile je
Anbieter:

| Spalte | Inhalt |
|---|---|
| Quelle | Name mit einem Zeichen für den Zustand |
| Für | Kurse, Unternehmen, Nachrichten, Zinsen, Termine oder Artikel |
| Stand | ob er liefert und was zuletzt kam, sonst der Grund in einem Satz |
| Zuletzt | wann zuletzt wirklich Daten kamen, auch vor dem letzten Neustart |
| Nächster Schritt | der eine Klick, der hilft; leer, wo nichts zu tun ist |
| Liefert | was der Anbieter gibt; von Haus aus ausgeblendet, steht auch im Hinweis unter der Maus |

Der Hinweis unter der Maus nennt die Bedingungen des Anbieters und jeden seiner Teile einzeln, zum Beispiel jeden Feed mit
seiner Fehlermeldung. Im Rechtsklick-Menü stehen „Jetzt prüfen“, „Ausschalten“ (Finnhub, Marketaux, GDELT) und der Weg zum Zugang.

Schlüssel, Name und Adressen werden hier nicht eingetragen. Der Schritt „Schlüssel eintragen“ führt auf die Seite „Zugänge“, der
Cursor steht dann im richtigen Feld. Nach dem Eintragen fragt das Programm die Quelle sofort, und Nachrichtenfenster wie Berater
lesen neu, ohne dass jemand etwas aktualisieren muss.

| Stand | Bedeutung | Schritt |
|---|---|---|
| liefert | jeder gefragte Teil hat geantwortet | |
| liefert teilweise | ein Teil liefert, ein anderer nicht; der Grund steht dabei | je nach Grund |
| antwortet, hat aber noch nichts geliefert | die Quelle ist erreichbar, es gab nur nichts Neues | |
| noch nicht gefragt | seit dem Start hat niemand die Quelle gebraucht | Jetzt prüfen; nichts bei Morgan Stanley, dort gibt es nur etwas zu einem bestimmten Schein zu fragen |
| wartet | es fehlt etwas, das nur der Nutzer geben kann | Anmelden, Schlüssel eintragen, KeePass koppeln, Kontakt eintragen, Feeds wählen, Abo anlegen, Adresse eintragen |
| liefert nicht | die letzte Abfrage ist gescheitert, mit Grund | Erneut prüfen; nichts, wenn das Tageskontingent verbraucht ist |
| ausgeschaltet | der Nutzer hat den Anbieter ausgeschaltet | Einschalten |

Ist KeePass nur geschlossen, schaut das Fenster alle zehn Sekunden nach, solange es im Vordergrund steht. Wer KeePass öffnet und
zurückkommt, findet die wartenden Quellen schon gefragt.

Vor der Anmeldung und nach einer Trennung wartet comdirect. Dass ein Fenster dann schon nach Kursen fragt, ist keine gescheiterte
Abfrage: Sie hat comdirect nie erreicht.

## Wann gefragt wird

Der Zustand entsteht aus den Abfragen, die das Programm ohnehin macht. Nur was niemand gebraucht hat, wird eigens geprüft, mit
einer kleinen Frage je Anbieter (`SourceChecks`):

- 60 Sekunden nach dem Start und 75 Sekunden nach der Anmeldung bei comdirect,
- wenn der Nutzer das Fenster öffnet,
- nachdem er einen Zugang, einen Feed oder einen Schalter geändert hat (`MarketIntel.sourcesChanged`),
- wenn er es verlangt: eine Zeile oder alle zusammen.

Manches holt sich das Programm im Hintergrund, nach eigenem Plan oder sobald ein Fenster es braucht: Wechselkurse und Zinskurven,
die Geschäftszahlen für den Screener, Berichtstage und erwartete Quartalszahlen, Stammdaten der Optionsscheine. Auch diese Abrufe
stehen hier, jeder als Teil seines Anbieters. Ist der letzte bei Wechselkursen, Zinskurven oder Geschäftszahlen gescheitert, holt
„Erneut prüfen“ sie gleich noch einmal.

Informer und Kundenbereich brauchen den Browser und werden nacheinander gelesen, Marketaux gibt nur 25 Antworten am Tag. Von
selbst fragt das Programm diese drei höchstens einmal am Tag.

## Im Protokoll

Jeder Wechsel eines Zustands steht einmal in `logs/aitrader-0.log`, nach den Prüfungen folgt eine Zusammenfassung:

```
Datenquelle SEC EDGAR: liefert (Pflichtmeldungen 40 in 0,6 s)
Datenquelle Finnhub: wartet: KeePass ist noch nicht mit dem Programm gekoppelt
12 von 19 Datenquellen liefern. comdirect-Kundenbereich wartet: nicht angemeldet | …
```

Im Protokoll stehen nur Anbieter und Umstände, nie eine abgerufene Adresse, ein Schlüssel, Cookies oder etwas aus dem Konto. Was
von den Kundenseiten der comdirect gelesen wurde, steht in eigenen Zeilen, siehe
[Unternehmensdaten](../research/unternehmensdaten.md).

## Eine Quelle ergänzen

1. In `SourceCatalog` (Desktop, `demo.ui.fx.research.sources`) eine `DataSource`: Kennung, Name, Gruppe, was sie liefert,
   Bedingungen.
2. Beim Zusammenstecken anmelden: `sources.add(quelle, bedarf, frage)`. `bedarf` sagt, was fehlt (`SourceNeed`: Schlüssel, KeePass,
   Anmeldung, Kontakt, Einrichtung) und läuft im Hintergrund. `frage` ist eine kleine Abfrage über denselben Port, den das Programm
   sonst nutzt; ohne sie wird die Quelle nie von selbst geprüft.
3. Jede Abfrage durch `sources.watch(kennung, teil, abfrage, anzahl)` führen. Für Nachrichten, Zinsen, Kennzahlen und Artikel gibt es das
   fertig in `Watched`. Antwort und Fehler gehen unverändert an den Aufrufer.
   Wer nach eigenem Plan im Hintergrund liest und keinen wartenden Aufrufer hat, bekommt stattdessen einen `RequestReport`
   (`Watched.requests`) und meldet darüber jeden Abruf; er darf damit beginnen, bevor die Quelle angemeldet ist. Mit `alsoCheck` nimmt
   die Prüfung ihn mit (Beispiel: `RateReaders`).
4. Ein Fehler, bei dem der Nutzer etwas tun kann, wird als `SourceTrouble` geworfen: `waiting(…)`, bevor gefragt wurde, `refused(…)` nach
   einer Ablehnung. „Kennt dieses Unternehmen nicht“ ist kein Fehler der Quelle, sondern `NotCovered`. Der Text steht so im Fenster und
   im Protokoll, darum in Klartext und ohne Adressen. Ist ein Tageslimit erreicht, enthält er das Wort „Tageskontingent“, daran
   erkennt die Seite „Zugänge“ den Zustand. Ohne Verbindung zu comdirect werfen die Anschlüsse `NotConnected`; wer die Antwort
   weitergibt, nennt diesen Grund und nicht „kein Kurs gefunden“.
5. Braucht die Quelle einen Schlüssel oder eine Adresse, kommt eine Zeile in `DataAccesses` dazu, siehe
   [Zugänge und Schlüssel](../zugangsdaten.md).
6. Für die Demo steht in `DemoSources` ein erfundener Zustand.

Die Klassen des Verzeichnisses liegen im Kern unter `application/sources` und kennen weder JavaFX noch einen Anbieter. Wer wissen will,
wie es um einen Anbieter steht, fragt `MarketIntel.get().sources()`: `of(kennung)`, `all()`, `observe(…)`. Wer selbst neu laden
will, sobald der Nutzer an den Quellen etwas geändert hat, nimmt `MarketIntel.get().onSourcesChanged(…)`.
