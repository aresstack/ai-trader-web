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

Die Meldungen kommen nacheinander und in der Reihenfolge, in der etwas geschah, auch wenn mehrere Abrufe nebeneinander
laufen. Die letzte Meldung zu einem Markt stimmt also immer. Wer zuhört, gibt die Arbeit gleich weiter: Solange er
rechnet, warten die Meldungen dahinter.

## Regeln des Sammlers

1. **Was gerade zu sehen ist, kommt zuerst.** Ist der gezeigte Markt noch leer, laden drei Abrufe nebeneinander,
   sonst immer nur einer mit Pause dazwischen.
2. **Erst ein Jahr für alle Märkte, dann die Tiefe.** Wünsche bis 300 Handelstage gehen vor, danach folgen die
   Jahre dahinter.
3. **Je Handelstag einmal.** Nachgelesen wird erst, wenn die Heimatbörse geschlossen hat (New York und Xetra mit
   ihren Feiertagen, plus 30 Minuten). Nur der gezeigte Markt wird während der Handelszeit alle 20 Minuten frisch.
4. **Ohne Verbindung wartet er**, nach mehreren Fehlern immer länger (10 Sekunden bis 5 Minuten), und macht von
   allein weiter. Was gespeichert ist, bleibt die ganze Zeit lesbar.
5. **Bereinigte Kurse:** Passt ein älterer Tag nicht mehr zum gespeicherten Kurs, wird die Aktie vollständig neu
   gelesen und als „vollständig neu“ gemeldet. Alles, was daraus berechnet wurde, ist dann hinfällig.

Im Speicher bleiben nur die letzten 300 Kerzen der zuletzt gefragten Aktien. Antwortet der Broker auf zehn Jahre mit
Wochenkerzen, fragt `BrokerDailySource` nach einem kürzeren Zeitraum.

## Aktiensplits, Dividenden und widersprüchliche Quellen

**Aktiensplits** stehen im Bestand schon in heutigen Aktien: Aus einer Aktie zu 400 werden vier zu 100, und alle Tage
davor sind durch vier geteilt, die Stückzahlen mal vier genommen. Niemand muss das selbst tun. `SplitRepair` erkennt
einen Split auf drei Wegen:

| Wann | Woran |
|---|---|
| Am ersten Handelstag | Springt die Eröffnung um mehr als das 1,4fache, wird der Kurs der Aktie abgefragt. Nennt er den Schluss des Vortags in neuen Aktien, ist es ein Split, sonst ein Kurssturz. |
| Ab dem Abend, auch in alten Beständen | Allein an den Kerzen: Eröffnung und Schluss passen zu einem runden Verhältnis ab 2 : 1, der Tag ist ruhig, und es wird nicht mehr gehandelt, als die neue Stückzahl erklärt. Ein echter Kurssturz oder ein Übernahmeangebot fällt an mindestens einem davon durch. |
| Solange der Broker die Tage davor noch in alten Aktien nennt | Sie weichen genau um das Verhältnis vom Bestand ab, die Tage danach nicht. Sie werden umgerechnet, statt die Aktie jedes Mal vollständig neu zu lesen. |

Jeder Split steht einmal im Protokoll („Aktiensplit 4 : 1 bei …“) und wird als „vollständig neu“ gemeldet. Verhältnisse
unter 2 : 1 erkennt nur der erste Weg, weil ein gewöhnlicher Kurssturz genauso aussieht.

**Dividenden** bleiben in den Kursen, so wie jede Kursanzeige sie nennt. Wo die Gesamtrendite zählt (Schwankung, Beta,
Trefferquoten), nimmt `PriceHistory` sie mit den Ausschüttungen aus `StoredDividends` heraus.

**Widersprüchliche Quellen:** `CloseWatch` vergleicht bei jeder Kursabfrage der Anwendung einmal je Aktie und Tag den
gespeicherten Schlusskurs mit dem Vortagesschluss, den der laufende Kurs nennt. Liegen sie mehr als fünf Prozent
auseinander, steht eine Warnung im Protokoll („Zwei Quellen laufen auseinander: …“). Bei Wechselkursen macht das der
gemeinsame Dienst (siehe [Währungen](../domain/waehrungen.md)).

## Noch nicht mit einer echten Anmeldung geprüft

- ob der Kurs am ersten Tag nach einem Split den Vortagesschluss schon in neuen Aktien nennt

- wie lange der erste Durchgang je Markt dauert und ob der Broker bei drei Abrufen nebeneinander bremst
- ob zehn Jahre als Tageskerzen geliefert werden
- ob die Tageskerzen den laufenden Tag enthalten und wann der Schlusskurs feststeht
