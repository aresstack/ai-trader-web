# Watchlist: welcher Wert braucht heute Aufmerksamkeit?

Wer auf die Watchlist schaut, soll in drei Sekunden wissen, welcher seiner Werte heute wichtig ist und warum. Dafür
steht unter dem Namen höchstens ein Grund, und was wichtig ist, steht oben.

## Was das Fenster zeigt

| Teil | Inhalt |
| --- | --- |
| Leiste | Liste wählen, Lupe, Reihenfolge, Ansicht, Menü „…“; ab 700 Pixel Breite mit Worten |
| Zeilen (schmal) | zwei Zeilen je Wert: Name und Hinweis, rechts Kurs und Veränderung, dazwischen die kleine Linie |
| Tabelle (breit) | Name, Linie, Kurs, Prozent, Hinweis; alles Weitere als Spalte zum Einschalten |
| Vorschau | Karte neben der Zeile, sobald die Maus darauf ruht: Gründe als ganze Sätze, Chart, Spannen, Termin, Meldung, seit wann beobachtet |
| Fußzeile | „12 steigen, 5 fallen, im Mittel +0,4 %“, dazu der stärkste und der schwächste Wert; ein Klick wählt ihn aus |

- **Ansicht:** „Automatisch“ nimmt unter 440 Pixeln die Zeilen, darüber die Tabelle. Beide zeigen dieselben Werte in
  derselben Reihenfolge, die Auswahl bleibt beim Wechsel erhalten.
- **Reihenfolge:** „Wichtiges zuerst“ ist die Vorgabe. Werte mit einem Hinweis ab `WatchHint.TODAY` stehen im Abschnitt
  „Heute wichtig“, alle anderen darunter in der eigenen Reihenfolge und in ihren Gruppen. „Größte Bewegung“, „Name“ und
  „Nächster Termin“ ändern nur den Blick; die eigene Reihenfolge wird nie überschrieben. In der Tabelle sortiert auch
  der Klick auf einen Spaltentitel.
- **Suche:** `Strg+F` oder einfach tippen. Gesucht wird in Name, WKN, ISIN, Gruppe und Hinweis.
- **Klick auf den Hinweis:** führt in ein Fenster zu genau diesem Wert. Zeigt schon eins dieser Art den Wert, kommt es
  nach vorn, sonst öffnet sich ein neues (`HintOpening`).
- **Entfernen, Liste löschen:** geht über `WorkspaceCommand`, damit bringt `Strg+Z` alles zurück, auch in sein Fenster.
- Ansicht, Reihenfolge, Spalten, Breiten, eingeklappte Gruppen und die gezeigte Liste gehören zum Fenster und werden mit
  der Perspektive gespeichert (`PanelSettings.WatchlistSettings`). Zwei Watchlist-Fenster können verschiedene Listen
  verschieden zeigen. Werte und Gruppen gehören zur Liste und stehen in `watchlists.xml`.

## Einen Hinweis beisteuern

`application.watchlist.WatchHints` sammelt die Gründe. Wer etwas über einen Wert weiß, meldet sich einmal an, die Listen
zeigen je Wert den dringendsten Hinweis und in der Vorschau alle:

```java
setup.services().find(WatchHints.class).ifPresent(hints -> hints.register(new WatchHints.Source() {
    @Override public List<WatchHint> hints(Watched value) {
        return board.idea(value.key()).map(idea -> List.of(new WatchHint(WatchHint.LOOK, WatchHint.Symbol.IDEA,
                "Kaufidee", idea.sentence(), WorkspaceCommand.OpenPanel.of(PanelKind.IDEAS)))).orElse(List.of());
    }

    @Override public Subscription onChange(Runnable changed) {
        return board.onChange(changed);
    }
}));
```

- `hints` wird oft und auf dem Oberflächen-Thread gefragt: aus dem Gedächtnis antworten, nie warten. Was geholt werden
  muss, holt die Quelle nach `follow(…)`; dort stehen die Werte, die gerade in einer Liste zu sehen sind.
- Der Text steht in der Zeile und hat höchstens rund 26 Zeichen, der ganze Satz kommt in `detail`.
- Der Rang entscheidet. Bis zu neun Punkte über der Stufe ordnen Hinweise derselben Stufe:

| Stufe | Bedeutung | Beispiel |
| --- | --- | --- |
| `ACT` 90 | jetzt etwas tun | „Alarm ausgelöst“ |
| `TODAY` 70 | passiert heute | „Zahlen heute Abend“, „Meldung vor 20 Minuten“ |
| `LOOK` 50 | einen Blick wert | „neues Jahrestief“, „Muster erkannt“ |
| `SOON` 30 | in den nächsten Tagen | „Zahlen am Donnerstag“ |
| `KNOW` 10 | gut zu wissen | „im Depot“ |

Angemeldet sind bisher Termine (`WatchDates`), Meldungen (`WatchNews`), Kursbewegungen, Hoch und Tief, Volumen und
Muster (`PriceHints`), Kursalarme (`AlarmHints`) und das Depot (`HoldingHints`). Geht eine Quelle kaputt, fehlen nur ihre
Hinweise.

## Woher die Zahlen kommen

- **Tagesstatistik** (`FiguresBook`): Hoch und Tief von 52 Wochen, übliches Volumen, übliche Bewegung, die letzten vier Wochen
  und erkannte Muster aus den Tageskerzen eines Jahres. Einmal am Tag je Wert, nacheinander mit einer kleinen Pause, und
  nur für Werte, die gerade zu sehen sind. Gespeichert unter `watchlist/cache/figures.json`: Vor der Anmeldung
  zeigt die Liste daraus den letzten bekannten Stand.
- **Linie des Tages** (`DayLines`): aus den Kerzen des Tages, danach verlängert jeder neue Kurs die Linie.
- **Alle Fenster teilen sich eine Quelle** (`WatchDesk`): Zehn Watchlists fragen den Broker nicht öfter als eine.
- **Abonnements:** Umgruppieren und Umsortieren behält sie; nur neue Werte abonnieren, entfernte kündigen.

## Eine Spalte ergänzen

Der Katalog `QuoteColumn` nennt je Spalte Titel, Beschreibung, Art, Breite und den Rohwert aus einem `Watched`; fehlende
Werte sind `null` und sortieren immer zuletzt. Eine Spalte, deren Inhalt ein anderer Teil des Programms kennt, kommt über
`SuppliedColumn.offer(…)`; so stehen dort die Kursalarme.

## Aufbau

| Klasse | Aufgabe |
| --- | --- |
| `WatchWindow` | setzt das Fenster zusammen, wählt die Ansicht |
| `WatchModel` | die Werte einer Liste mit ihren Kursen, Linien und Hinweisen |
| `WatchSection` | Abschnitte und Reihenfolge, ohne Oberfläche getestet |
| `WatchLines`, `WatchTable` | die beiden Ansichten |
| `WatchPreview`, `WatchFooter`, `WatchBar`, `WatchMenus` | Vorschau, Fußzeile, Leiste, Menüs |
| `WatchDesk` | was sich alle Watchlist-Fenster teilen |

## Grenzen

ISIN und WKN kommen beim Hinzufügen aus der Instrumentensuche. Ältere Einträge ohne diese Angaben zeigen „–“ und bekommen
keine Termine und keine Meldungen, bis sie neu hinzugefügt werden. „seit 12. Dezember“ gibt es für Werte, die vor dieser
Version hinzugefügt wurden, erst ab dem ersten Kurs danach.
