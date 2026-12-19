# Wiederverwendbare Indikatorprofile

Ein Indikatorprofil ist eine benannte Liste von Indikatoren mit ihren Parametern. Die Reihenfolge der Liste ist die Reihenfolge der Indikatorbereiche unter dem Chart.

## Bedienung

Alles liegt im bestehenden Indikator-Popup des Charts, unterhalb der aktiven Indikatoren:

- **Profil anwenden:** Profil in der Auswahl wählen. Es ersetzt die Indikatoren des Charts; Instrument, Zeitraum, Intervall, Darstellung, Volumen und Vergleiche bleiben unverändert. Stimmen die Indikatoren des Charts mit einem Profil überein, zeigt die Auswahl dieses Profil an.
- **Neues Profil (+):** speichert die aktuellen Indikatoren unter einem Namen, der direkt im Popup eingegeben wird.
- **Profil verwalten (…):** wirkt auf das gewählte Profil, auch wenn seine Indikatoren danach im Chart geändert wurden: erneut anwenden (Änderungen verwerfen), mit aktuellen Indikatoren überschreiben, umbenennen, duplizieren, als Standard für neue Charts markieren, löschen (mit Rückfrage).
- **Standardprofil:** zusätzlich unter Einstellungen > Darstellung wählbar. Es füllt nur neu geöffnete Charts ohne gespeicherte Konfiguration, auch die Charts einer neuen leeren oder aus einer Vorlage erstellten Perspektive; bestehende und aus Perspektiven wiederhergestellte Charts bleiben, wie sie sind.

Namen sind ohne Beachtung der Groß-/Kleinschreibung eindeutig; ein doppelter Name erhält eine laufende Nummer.

## Architektur

| Teil | Ort |
|---|---|
| `IndicatorProfile`, `IndicatorProfileSet`, `IndicatorProfiles` (Anwendungsfall) | `ai-trader-core`, Paket `application.profiles` |
| Port `IndicatorProfileStore` | `ai-trader-core`, Paket `application.port` |
| `JsonIndicatorProfileStore` | `ai-trader-desktop`, Paket `workspace` |
| `IndicatorProfileBar` im `IndicatorPopup` | `ai-trader-desktop`, Paket `chart` |
| Standardprofil für neue Charts | `WorkspaceCommandBus.withIndicatorProfiles`, `Perspectives.setFreshChartSettings` |

Profile speichern die Indikatoren als `OverlaySpec`, also im selben Format wie die Chartkonfiguration der Perspektiven. Der Kern kennt dadurch den Indikatorkatalog nicht, und Parameter oder Darstellungsoptionen späterer Versionen werden unverändert mitgespeichert. Unbekannte Indikatortypen bleiben im Profil erhalten und werden beim Anwenden übersprungen; das Popup weist darauf hin.

## Datei

`~/.ai-trader/indicator-profiles.json`, Schema-Version 1:

```json
{
  "schemaVersion" : 1,
  "defaultId" : "…",
  "profiles" : [ {
    "id" : "…",
    "name" : "Trend",
    "indicators" : [ { "type" : "SMA", "parameters" : { "period" : "50.0" } } ]
  } ]
}
```

Beim Laden werden Einträge ohne Namen verworfen, fehlende oder doppelte IDs neu vergeben und ein Standardprofil ohne passendes Profil entfernt. Eine Datei aus einer neueren Schema-Version wird nicht überschrieben, sondern mit einer Meldung abgelehnt. Die Perspektiven-Datei ändert sich nicht.
