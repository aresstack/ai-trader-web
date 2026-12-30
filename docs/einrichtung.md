# Einrichtung

Stand: 2026-12-30.

Nach der Installation öffnet sich beim ersten Start das Fenster „Einrichtung“. Es hat vier kurze Schritte. Jeden
kannst du überspringen, in beliebiger Reihenfolge anklicken und später nachholen: Menü ☰ → Einstellungen →
„Allgemein“ → „Schritt für Schritt“.

| Schritt | Was du dort tust | Wenn du ihn auslässt |
|---|---|---|
| Anmelden | KeePass koppeln, bei comdirect anmelden, automatische Anmeldung einschalten | du meldest dich von Hand im Browser an, Schlüssel lassen sich nicht aufbewahren |
| Nachrichten und Daten | Schlüssel für Finnhub und Marketaux, Name und E-Mail-Adresse für die SEC; alle drei sind kostenlos | internationale Nachrichten und Insidergeschäfte fehlen |
| Berater | Schlüssel von OpenRouter, die beiden Sprachmodelle, wer vorliest und mit welcher Stimme | die Berater antworten nicht |
| Mein Handel | Märkte, Haltedauer, Produkte, höchster Verlust und Einsatz je Handel | es gelten vorsichtige Standardwerte |

- Der Knopf unten sagt vorher, was passiert: „Weiter“, wenn in dem Schritt etwas eingerichtet ist, sonst „Überspringen“.
- Was du wählst, wird gespeichert, sobald du den Schritt verlässt. Schlüssel gelten sofort nach dem Einfügen.
- Ein Häkchen am Reiter heißt: Dieser Schritt hat, was das Programm braucht.
- Schließt du das Programm mittendrin, geht es beim nächsten Start an derselben Stelle weiter. Schließt du nur das
  Fenster, gilt die Einrichtung als erledigt.
- **Von einem anderen Rechner kommen:** Der Link „Sicherung einlesen“ links unten holt deine Daten aus einer Sicherung
  zurück und startet das Programm neu. Danach fehlt nur noch, KeePass auf diesem Rechner zu koppeln
  ([mehr](architecture/sicherung.md)).

Danach öffnet sich das Fenster „Heute“ (`docs/architecture/startseite-heute.md`).

## Für neue Funktionen

- `FirstStart` (Paket `demo.ui.fx.setup`) entscheidet einmal, ob das Programm neu ist: bevor es selbst etwas in den
  Datenordner schreibt, und nur, wenn dort nichts vom Nutzer liegt (`DataFolder.unused`). Das Ergebnis und der erreichte
  Schritt stehen in `setup.json`. Die Datei gehört zum Rechner und wird nicht mitgesichert. Wer das Programm schon
  hatte, sieht die Einrichtung nie von selbst; Demo und Aufrufe mit Startparametern auch nicht.
- Die Schritte sind Seiten wie die der Einstellungen (`LoginStep`, `DataStep`, `AdvisorsStep`, `TraderPage`) und stehen in
  `SettingsPages.steps()`. Sie zeigen dieselben Karten wie die Einstellungen, nur weniger davon
  ([Einstellungsfenster](architecture/settings-window.md)). Eine Einstellung wird also nie zweimal gebaut.
- `done(…)` setzt das Häkchen und macht aus „Überspringen“ „Weiter“. Meldet ein Schritt mit `problem(…)` etwas
  Unvollständiges, wird er beim Weitergehen ausgelassen und nicht gespeichert.
- Etwas gehört nur in die Einrichtung, wenn das Programm ohne es deutlich weniger kann. Alles andere bleibt in den
  Einstellungen.

Getestet in `SetupWindowTest`, `AdvisorsPageTest` und `FirstStartTest`.
