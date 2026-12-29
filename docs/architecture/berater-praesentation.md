# Berater zeigen im Programm

Ein Berater (ein Modell im Programm oder ein Assistent von außen über MCP) kann jedes Fenster öffnen, lesen,
bedienen und darin etwas einrahmen, wie bei einer Präsentation. Die Werkzeuge stehen in derselben
`DeskToolbox` wie `desk_screenshot` und `desk_state`.

## Werkzeuge

| Werkzeug | Wirkung |
|---|---|
| `view_list` | offene Fenster der aktiven Perspektive und die Fensterarten, die sich öffnen lassen |
| `view_open(kind, instrument?)` | öffnet ein Fenster oder holt es nach vorn; ein Chart desselben Werts wird nicht doppelt geöffnet |
| `view_read(panel, rows?, from?, containing?)` | Einstellungen mit ihren Wahlmöglichkeiten, Tabellen zeilenweise, Texte, und was das Fenster malt (z. B. erkannte Muster mit Id) |
| `view_set(panel, setting, value)` | stellt eine Einstellung wie der Nutzer: Auswahl, Filtertext, Schalter, Reiter |
| `view_point(panel, target, table?, select?)` | holt das Fenster nach vorn, rollt das Ziel in Sicht und rahmt es ein |
| `view_point_end` | nimmt den Rahmen weg |
| `whiteboard_draw`, `whiteboard_read`, `whiteboard_erase` | zeichnet auf dem [Whiteboard](whiteboard.md), liest es und entfernt eigene Elemente |

| `chart_read(panel, candles?)` | Intervall und Spanne der Kerzen, Indikatoren (auch die wählbaren), Zeichnungen mit Id und Urheber, Zeichenwerkzeuge, Hervorhebungen, auf Wunsch die letzten Kerzen |
| `chart_draw(panel, tool, points, text?, colour?, dash?, extend?)` | zeichnet mit einem Zeichenwerkzeug des Charts; Anker als `Zeit Kurs; Zeit Kurs` |
| `chart_erase(panel, drawings)` | löscht Zeichnungen: eigene frei, die des Nutzers nach dessen Einstellung |
| `chart_indicator(panel, indicator, show?, parameters?)` | blendet einen Indikator ein (fügt ihn nötigenfalls hinzu) oder aus |
| `chart_highlight(panel, pattern, colour?)` | lässt alle Muster einer Art in einer Neonfarbe leuchten |
| `chart_highlight_end(panel, highlight?)` | nimmt eine Hervorhebung oder alle wieder weg |

Ziel von `view_point` ist die Id eines gemalten Elements, eine Zeilennummer, Worte einer Zeile, der Name einer
Einstellung oder ein Wort aus den Texten des Fensters.

## Wer die Werkzeuge benutzt

- Ein Assistent von außen über MCP (der Forschungsberater): alle Werkzeuge der `DeskToolbox`.
- Die Modelle im Programm (Politik, Handel, auch das gründliche zweite Modell): `OpenAiCompatibleAdvisorModel`
  bietet ihnen dieselbe Toolbox an und führt ihre Aufrufe aus, bis zu zehn Runden je Antwort. Ausgenommen sind
  die Werkzeuge für den Assistenten von außen (`advisor_say`, `advisor_asked`, `work_wait`, `work_done`) und
  `desk_screenshot`, weil diese Modelle kein Bild ansehen (`Staff.offered`). Kurse, Nachrichten und Depot liest
  ein Berater so aus den Fenstern; `AdvisorBrief` sagt ihm das nur, wenn die Werkzeuge wirklich angeboten sind.
  Ein Werkzeug, das scheitert, meldet dem Modell den Grund in Worten.

## Wie ein Fenster dazu kommt

Nichts, in den meisten Fällen. `PanelReader` liest ein Fenster aus dem, woraus es gebaut ist: Tabellen, Listen
und Bäume werden Zeilen aus Text (so wie sie auf dem Bildschirm stehen), Auswahlfelder, Textfelder, Schalter,
Auswahlmenüs und Reiter werden Einstellungen. Der Name einer Einstellung ist die erste Zeile ihres Tooltips,
sonst ihr Platzhalter, ihre Beschriftung oder ihre Id. Ein neues Fenster ist damit ohne eigenen Code lesbar und
bedienbar, solange seine Bedienelemente einen Tooltip oder eine Id haben.

Nur was ein Fenster selbst malt, muss es selbst sagen: `WorkspacePanel.presentable()` liefert ein
`Presentable` mit

- `items()`: was sich benennen und zeigen lässt (Id und Text),
- `show(id)`: bringt es in Sicht und markiert es auf die Art des Fensters; liefert die Fläche für den Rahmen,
- `release()`: nimmt die Markierung zurück,
- `choices()`: Einstellungen, die nicht als Bedienelement auf der Fläche liegen (beim Chart Zeitraum, Intervall
  und Darstellung, die im Einstellungsmenü stehen).

Der Chart ist das erste Beispiel (`ChartPresentation`): Seine Elemente sind die erkannten Muster. `show`
verschiebt den Ausschnitt, bis das Muster ganz zu sehen ist, und zeichnet dessen Linien wie unter der Maus. Welche
Muster der Chart sucht und ob der Nutzer sie ausgeblendet hat, bleibt unberührt.

## Im Chart zeichnen, Indikatoren schalten, Muster leuchten lassen

`ChartTools` (registriert aus `ViewTools.register`) arbeitet auf dem Chart eines Fensters
(`ChartPresentation.view()`).

- **Zeichnen**: `chart_draw` legt eine `Drawing` mit den Werkzeugen der `DrawingTools`-Registry an, also mit
  jedem Werkzeug, das auch der Nutzer hat. Sie trägt das Attribut `by=advisor` (`DrawingLayer.byAdvisor`), wird
  wie jede Zeichnung je Wert gespeichert, und der Nutzer kann sie verschieben, umfärben und löschen. Eine
  waagerechte Linie nimmt einen Kurs allein, eine senkrechte eine Zeit allein.
- **Indikatoren**: Einblenden fügt hinzu, was fehlt (`HistoricalChartView.showIndicator`); Ausblenden versteckt
  nur (`setIndicatorHidden`), das Kästchen oben links bleibt, ein Klick holt den Indikator zurück.
- **Leuchten**: `GlowLayer` hält die Hervorhebungen eines Charts. Eine Hervorhebung nennt Musterarten, nicht
  einzelne Funde: `HistoricalChartView.recomputeGlow` sucht sie mit jeder neuen Kerze selbst in den Kerzen, also
  unabhängig davon, welche Muster der Chart zeigt oder ob der Nutzer sie ausgeblendet hat. Formationen leuchten
  entlang ihrer Linien, Kerzenmuster als Rahmen um ihre Kerzen; gezeichnet wird in mehreren Strichen vom
  breiten, blassen Hof zum hellen Kern (kein Effekt-Filter), und eine neue Hervorhebung blendet in 0,6 s auf.
  Jede Hervorhebung bekommt die nächste freie Farbe aus `GlowLayer.NEON` (Türkis, Pink, Gelb, Violett, Orange,
  Blau, Limette, Weiß; kein Grün und kein Rot, die gehören den Kerzen), oder die, die der Berater nennt. Das
  Werkzeug nennt dem Berater die Farbe, damit er „die türkisen“ sagen kann. Hervorhebungen werden nicht
  gespeichert und enden mit dem Wechsel des Werts.
- **Wegnehmen**: der Berater mit `chart_highlight_end`, der Nutzer per Rechtsklick auf ein leuchtendes Muster
  (`HistoricalChartView.glowMenu`): nur dieses, die ganze Hervorhebung, oder alle.

### Stufen

Zeigen ist frei: zeichnen, hervorheben, Hervorhebungen wegnehmen, Indikatoren ein- und ausblenden und eigene
Zeichnungen löschen braucht keine Rückfrage. Etwas wegnehmen, das der Nutzer gemacht hat, ist eine Stufe
darüber (`AdvisorRights`): Für seine Zeichnungen wählt der Nutzer unter Einstellungen, Reiter „Berater“,
zwischen „Nie“, „Nach Rückfrage“ (Standard) und „Immer“. Bei „Nach Rückfrage“ erscheint ein Dialog; ohne
Antwort binnen 90 Sekunden bleibt alles stehen. Das Werkzeug sagt dem Berater, was gelöscht wurde und was nicht.

## Der Rahmen

`Spotlight` zeichnet überall denselben bernsteinfarbenen Rahmen, immer nur einen. Er folgt seinem Ziel nach
jedem Layout, endet an der Kante des Fensters, und er verschwindet, wenn der Berater auf etwas anderes zeigt
oder der Nutzer in dem Fenster eine Maustaste drückt.

## Grenzen, mit Absicht

- Kein Werkzeug drückt einen Knopf. Ein Knopf tut etwas (senden, löschen, stornieren); Einstellungen wählen nur
  aus, was zu sehen ist.
- Das Orderfenster und das Beraterfenster werden gezeigt und gelesen, aber nicht bedient
  (`ViewTools.operable`). Damit kann kein Werkzeug hier eine Order aufgeben, ändern oder streichen.

## Was noch fehlt

`AdvisorPresentationTest` öffnet jede Fensterart im Demo-Modus und liest sie. Ein Fenster, das ein Bild malt
und kein `Presentable` hat, meldet `view_read` ehrlich („malt außerdem ein Bild“). Die Liste `PICTURE_NOT_READ`
im Test ist leer: Ein neues Fenster mit Bild lässt den Test scheitern, bis es `Presentable` hat.

Was die malenden Fenster nennen und zeigen:

| Fenster | Elemente | Zeigen |
|---|---|---|
| Chart | erkannte Muster | Linien des Musters, Rahmen um seine Fläche |
| Marktkarte (`HeatMapView.presentation`) | Sektoren, Branchen, die 150 größten Kacheln mit Rendite | Rahmen um die Kachel oder das Feld |
| Kennzahlen-Chart (`FundamentalChartView.presentation`) | Geschäftsjahre mit ihren Werten | Rahmen um die Spalte des Jahres |
| Multi-Timeframe (`MultiTimeframeView.presentation`) | Zeiträume mit ihrer Veränderung | Linie des Zeitraums kräftiger, Rahmen um seinen Eintrag in der Legende |
| Weltlage (`GlobeView.presentation`) | Handelsplätze mit ihrer Sitzung | dreht zum Ort, öffnet die Karte des Landes und rahmt sie; danach gilt wieder die vorige Auswahl |

Der Branchenvergleich besteht nur aus Tabellen und braucht nichts Eigenes.

Offen:

- Hängt ein schwebendes Fenster der Mitte über den Rand der Arbeitsfläche, rückt `view_point` es so weit herein,
  dass das Gezeigte zu sehen ist (`ViewTools.bringIn`, Größe bleibt). Ein maximiertes Fenster und die
  Werkzeugfenster am Rand bleiben, wo sie sind; was in einem Fenster selbst abgeschnitten ist, wird nur so weit
  gerahmt, wie es zu sehen ist.
- Mit einem echten Modell und mit Live-Daten ist das Zeigen noch nicht durchgespielt.

## Anhänge und Vorschläge an der Eingabe

Der umgekehrte Weg: Der Nutzer gibt dem Berater etwas aus dem Programm mit, wie einen Dateianhang.

- `AdvisorAttachment` (Kern): Art, Name, Einzelheiten. Ein Anhang reist als Block im Text der Nachricht
  (`⟦Anhang · Art: Name⟧ … ⟦/Anhang⟧`), damit Speicherung, Modell und MCP unverändert bleiben; das Fenster zeigt
  den Block als Tag. `AdvisorBrief` erklärt dem Berater die Anhänge.
- `demo.ui.fx.assistant.AdvisorComposer`: die eine Stelle im Programm. `attach(...)` legt etwas an die nächste
  Frage und holt das Beraterfenster auf den Schirm; `worksIn(...)` merkt das Fenster, in dem zuletzt gearbeitet
  wurde (nie das Beraterfenster selbst; gemeldet von `PanelRegistry`).
- `Suggestions`: die kurzen Fragen im leeren Eingabefeld, je Art des Anhangs und je Fensterart. Der Anhang geht
  vor. Eine neue Art von Anhang braucht: eine Konstante mit ihren Fragen dort und einen Aufruf von
  `AdvisorComposer.get().attach(...)` im Fenster (Beispiele: `ChartPanel.askAdvisor`, `NewsPanel.askAdvisor`).
- Im Chart: Rechtsklick auf ein Mustersymbol, `CandleChart.setOnPatternMenu`, Menü in
  `HistoricalChartView.patternMenu`.
