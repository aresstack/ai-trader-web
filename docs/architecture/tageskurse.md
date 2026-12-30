# Tageskurse ganzer Märkte: ein Bestand, ein Abruf

Alles, was viele Wertpapiere auf einmal ansieht (Screener, Branchen, Marktkarte, die Messung von Mustern und
Signalen, die Weltlage), liest dieselben Tageskerzen. Geholt werden sie an genau einer Stelle.

| Baustein | Aufgabe |
|---|---|
| `DailyHistory` | Der Bestand. `series(…)` fragt bei Bedarf den Broker, `stored(…)` liest nur, was schon da ist. |
| `HistoryKeeper` | Der einzige Sammler. Er arbeitet im Hintergrund die Wünsche ab und sagt, was sich geändert hat. |
| `IndexUniverses` | Welche Aktien zu welchem Markt gehören (`sp500`, `ndx`, `dji`, `dax`, `mdax`, `sdax`, `tecdax`, `estoxx50`). |
| `DailyHistoryFiles` | Die Ablage: eine gepackte Datei je Aktie unter `research/history/<markt>/`, rund 30 KB für zehn Jahre. |

Alle drei Dienste stehen in `context.research()`.

## So benutzt man ihn

```java
keeper.want("muster", "sp500", HistoryKeeper.ALL_SESSIONS);   // dauerhaft halten, hier zehn Jahre
keeper.show("screener", "sp500");                             // dieses Fenster zeigt den Markt gerade: kommt zuerst dran
keeper.listen(new HistoryKeeper.Listener() {
    public void progressed(Progress p) { … }                  // 312 von 503, lädt / wartet / ohne Verbindung / fertig
    public void updated(Update u) { … }                       // Markt und ISINs: neue Tage, vollständig neu, nur der laufende Tag
});
history.stored(isin, HomeMarket.US)                           // jederzeit, aus mehreren Threads, ohne Abruf
```

Niemand sonst geht selbst durch einen Markt. Einzelne Aktien dürfen weiter mit `series(…)` geholt werden, auch das
landet im selben Bestand und wird gemeldet.

## Regeln des Sammlers

1. **Was gerade zu sehen ist, kommt zuerst.** Ist der gezeigte Markt noch leer, laden drei Abrufe nebeneinander,
   sonst immer nur einer mit Pause dazwischen.
2. **Erst ein Jahr für alle Märkte, dann die Tiefe.** Wünsche bis 300 Handelstage gehen vor, danach folgen die
   Jahre dahinter.
3. **Je Handelstag einmal.** Nachgelesen wird erst, wenn die Heimatbörse geschlossen hat (New York und Xetra mit
   ihren Feiertagen, plus 30 Minuten). Nur der gezeigte Markt wird während der Handelszeit alle 20 Minuten frisch.
4. **Ohne Verbindung wartet er**, nach mehreren Fehlern immer länger (10 Sekunden bis 5 Minuten), und macht von
   allein weiter. Was gespeichert ist, bleibt die ganze Zeit lesbar.
5. **Bereinigte Kurse:** Passt ein älterer Tag nicht mehr zum gespeicherten Kurs (Split), wird die Aktie vollständig
   neu gelesen und als „vollständig neu“ gemeldet. Alles, was daraus berechnet wurde, ist dann hinfällig.

Im Speicher bleiben nur die letzten 300 Kerzen der zuletzt gefragten Aktien. Antwortet der Broker auf zehn Jahre mit
Wochenkerzen, fragt `BrokerDailySource` nach einem kürzeren Zeitraum.

## Noch nicht mit einer echten Anmeldung geprüft

- wie lange der erste Durchgang je Markt dauert und ob der Broker bei drei Abrufen nebeneinander bremst
- ob zehn Jahre als Tageskerzen geliefert werden
- ob die Tageskerzen den laufenden Tag enthalten und wann der Schlusskurs feststeht
