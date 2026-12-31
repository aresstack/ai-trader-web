# Chartvorlagen

Eine Vorlage ist das Aussehen eines Charts unter einem Namen. Auf einen anderen Chart angewendet zeigt sie dort dasselbe,
egal um welches Wertpapier es geht. Sie ersetzt die früheren Indikatorprofile, die nur Indikatoren kannten.

## Was eine Vorlage enthält

| Teil | Inhalt |
|---|---|
| **Indikatoren** | Indikatoren mit Einstellungen, Farben und Tönen, dazu das Volumen |
| **Darstellung** | Kerzen oder Linie, Vergleiche, Muster, Indexbeiträge |
| **Zeitraum** | Zeitraum und Intervall |

Beim Speichern sind alle drei angekreuzt. Was fehlt, bleibt in einem Chart, wie es ist: Eine Vorlage nur mit Indikatoren lässt
Zeitraum und Kerzen in Ruhe. Nie enthalten ist, was zum Fenster gehört: ob es die Multi-Timeframe-Ansicht zeigt und ob das
Fenster eines Scheins dessen eigenen Kurs oder die Aktie dahinter zeigt.

„Standard“ steht immer an erster Stelle und lässt sich nicht ändern: So sieht ein neuer Chart aus, wenn niemand etwas anderes
will. Dazu gibt es vier Vorlagen zum Anfangen, benannt nach der Haltedauer: „Am selben Tag“, „Einige Tage“, „Einige Wochen“,
„Mehrere Monate“ (`StarterTemplates`). Sie sind Vorlagen wie alle anderen und lassen sich ändern und löschen.

## Bedienung

- **Anwenden:** Chart-Einstellungen > Vorlage, oder im Popup „Indikatoren“ in der Zeile „Vorlagen“. Zeigt das Fenster gerade die
  Multi-Timeframe-Ansicht, wechselt es zum Chart zurück.
- **Speichern:** das Plus in der Zeile „Vorlagen“ oder „Als Vorlage speichern …“ in den Chart-Einstellungen.
- **Verwalten:** der Knopf daneben wirkt auf die gewählte Vorlage, auch wenn der Chart inzwischen davon abweicht: erneut anwenden,
  mit diesem Chart überschreiben, umbenennen, duplizieren, Vorgabe, löschen (mit Rückfrage).
- **Vorgabe:** womit neue Charts anfangen, getrennt für Aktien, Indizes, Optionsscheine und Zertifikate, Fonds und Übriges. Im Chart
  unter Vorlage > „Vorgabe für …“, für alle Arten zusammen unter Einstellungen > Chart.
- **Berater** wählen eine Vorlage über die Einstellung „Vorlage“ des Chartfensters (`view_set`).

Welche Art zählt, bestimmt das Wertpapier des Fensters: Das Fenster eines Optionsscheins ist ein Schein, auch wenn der Chart die
Aktie dahinter zeichnet.

## Wechselt ein Fenster das Wertpapier

Ohne Vorgaben bleibt alles, wie es ist: Wer von einer Aktie zur nächsten oder zu einem Index klickt, behält Zeitraum und Indikatoren.
Erst wenn für die Art, die das Fenster verlässt, oder für die, zu der es wechselt, eine Vorgabe gewählt ist, nimmt der Chart die
Vorlage der neuen Art. Was der Nutzer für die alte Art geändert hat, ist wieder da, wenn das Fenster dorthin zurückkehrt
(`TemplateTurns`, je offenem Fenster, nicht gespeichert).

Charts einer eingebauten Perspektive behalten ihren eigenen Zeitraum, denn sie zeigen dasselbe Papier oft auf zwei Zeitebenen
nebeneinander; der Rest kommt aus der Vorgabe für Aktien. Bestehende und wiederhergestellte Charts bleiben, wie sie sind.

## Wo es steht

| Teil | Ort |
|---|---|
| `ChartTemplate`, `ChartTemplateSet`, `ChartTemplates` (Anwendungsfall), `ChartedKind`, `TemplateTurns` | `ai-trader-core`, Paket `application.chart.template` |
| Port `ChartTemplateStore` | `ai-trader-core`, Paket `application.port` |
| Vorgabe für neue Charts, Befehl `DressChart` (das ganze Aussehen eines offenen Charts) | `WorkspaceCommandBus.withChartTemplates`, `Perspectives.setFreshChartSettings` |
| `JsonChartTemplateStore`, `ChartSettingsJson` (dasselbe Format wie in den Perspektiven) | `ai-trader-desktop`, Paket `workspace` |
| `TemplateControl` (Menü, Auswahl für Berater), `TemplateBar` (Zeile im Popup), `StarterTemplates` | `ai-trader-desktop`, Paket `chart` |

Der Kern kennt den Indikatorkatalog nicht. Was eine neuere Version geschrieben hat, bleibt deshalb in der Vorlage erhalten und wird beim
Anwenden übersprungen; die Zeile weist darauf hin.

## Datei

`~/.ai-trader/chart-templates.json`, Schema-Version 1:

```json
{
  "schemaVersion" : 1,
  "defaults" : { "INDEX" : "…" },
  "templates" : [ {
    "id" : "…",
    "name" : "Trend",
    "parts" : [ "INDICATORS", "TIME" ],
    "settings" : { "range" : "SIX_MONTHS", "period" : "ONE_DAY", "indicators" : [ { "type" : "SMA", "parameters" : { "period" : "50.0" } } ] }
  } ]
}
```

Fehlt die Datei, liest das Programm einmal die Indikatorprofile früherer Versionen (`indicator-profiles.json`): Jedes wird eine
Vorlage nur mit Indikatoren, das frühere Standardprofil die Vorgabe für alle Arten. Die alte Datei bleibt unverändert liegen.
Einträge ohne Namen werden verworfen, fehlende oder doppelte Kennungen neu vergeben, Vorgaben ohne passende Vorlage entfernt. Eine
Datei aus einer neueren Schema-Version wird nicht überschrieben, sondern mit einer Meldung abgelehnt.
