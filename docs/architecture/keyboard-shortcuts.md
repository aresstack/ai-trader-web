# Konfigurierbare Tastenkombinationen

Stand: 2026-12-31. Tickets #22 und #638.

## Vorbild

Der alte Pro-Trader hatte unter Einstellungen einen Editor „Tastaturbefehle“ mit den Spalten „Funktion“ und „Tastaturbefehl“ (Quelle: `messages_de.properties`, Schlüssel `CDHotkeySettingsEditor.*`, `HotkeyDefinition.*` im Repository Miguel0888/AiTrader). Belegbar waren unter anderem „Suche Instrument“, „Layouts verwalten“ und „Einstellungen“; dazu kamen Bid/Ask-Hotkeys der Ordermaske. Diese Ordertasten übernehmen wir bewusst nicht.

## Aufbau

| Ebene | Klasse | Aufgabe |
|---|---|---|
| Fachkern | `application.shortcut.KeyChord` | Tastenkombination ohne UI-Toolkit; Speicherform `Ctrl+Shift+K`, Anzeige `Strg+Umschalt+K`; Prüfung auf unsichere Kombinationen |
| Fachkern | `application.shortcut.DeskShortcuts` | Katalog der benannten Befehle mit Standardbelegung |
| Fachkern | `application.shortcut.Shortcuts` | aktuelle Belegung, Konflikterkennung, Speichern nur der Abweichungen, Benachrichtigung bei Änderung |
| Port | `application.port.ShortcutStore` | Persistenz der Abweichungen |
| Desktop | `workspace.JsonShortcutStore` | `~/.ai-trader/shortcuts.json` |
| Desktop | `shortcut.FxShortcuts` | Accelerators der Hauptszene, Tooltips und Menüanzeige; bindet bei Änderung sofort neu |
| Desktop | `settings.ShortcutsPage` | Reiter „Tastenkombinationen“ in den [Einstellungen](settings-window.md) |

## Befehle und Standardbelegung

| Bereich | Befehl | Standard |
|---|---|---|
| Suche | Wertpapier suchen | Strg+K, zweite Belegung Strg+F |
| Ansichten | Chart, Kurse, Nachrichten, Depot, Watchlist, Suche, Order, KI-Assistent, Multi-Timeframe, Indizes öffnen oder fokussieren | Strg+Umschalt+C, Q, N, D, L, S, O, A, M, I |
| Perspektiven | Neu, Schließen, Nächste, Vorherige, 1. bis 9. aktivieren | Strg+T, Strg+W, Strg+Tab, Strg+Umschalt+Tab, Strg+1 … 9 |
| Chart | Weiteren Chart öffnen; Chartansicht zurücksetzen (fokussierter, sonst erster sichtbarer Chart) | nicht belegt; Strg+0 |
| Fenster | Hauptfenster maximieren/wiederherstellen; minimieren | F11; nicht belegt |
| Fenster | Fenster anordnen: nebeneinander; großes Fenster, übrige daneben; Raster | Strg+Umschalt+1, 2, 3 |
| Fenster | Anordnung der Perspektive zurücksetzen | nicht belegt |
| Fenster | Reiter in ein eigenes Fenster und zurück ([Regeln](../oberflaeche/reiter.md)) | Strg+Umschalt+R |
| Fenster | Reiter nach links; nach rechts | Strg+Umschalt+Bild auf; Strg+Umschalt+Bild ab |
| Allgemein | Letztes Schließen oder Löschen rückgängig machen ([Regeln](../oberflaeche/fensterplaetze.md#rückgängig)) | Strg+Z |
| Allgemein | Einstellungen öffnen; Hilfe zu dem Fenster, in dem man arbeitet (Trading-Schule, „Nachschlagen“) | Strg+, ; F1 |

Die bisher fest verdrahteten Kombinationen (Strg+K, Strg+F, Strg+T, Strg+W, Strg+Tab, Strg+1 … 9) bleiben unverändert Standard.

## Sicherheitsregeln

- Nur Navigationsbefehle. Nichts, was eine Order vorbereitet, sendet, ändert oder storniert, gehört in den Katalog. „Order öffnen“ zeigt nur die Ordermaske; Senden verlangt weiterhin die eigene Bestätigung.
- Jede Kombination braucht Strg, Alt oder Meta, oder ist eine Funktionstaste F1–F24. Tippen in Eingabefeldern löst so nichts aus.
- Strg+A/C/V/X/Y lassen sich nicht belegen, sie gehören dem Eingabefeld, Alt+F4 dem Betriebssystem.
- Strg+Z gehört zuerst dem Feld oder Whiteboard, in dem man arbeitet. Nur wenn dort nichts zurückzunehmen ist, holt
  es das zuletzt Geschlossene oder Gelöschte zurück.
- Die Accelerators hängen nur an der Szene des Hauptfensters. Modale Dialoge und andere Fenster lösen sie nicht aus. Nur die drei
  Tasten für Reiter gelten auch in einem Fenster neben dem Programm (`TabMenu.pressed`).
- Eine Taste, die auch eine Tabelle oder Liste kennt, etwa Bild ab, bekommt das Programm mit `FxShortcuts.onFirst` zuerst.

## Bedienung

Einstellungen › Tastenkombinationen: Feld anklicken und Kombination drücken, Entf oder Rücktaste entfernt die Belegung, ↺ stellt den Standard einer Zeile wieder her, „Alle auf Standard zurücksetzen“ alle. Konflikte und unzulässige Kombinationen werden rot markiert und unter der Seite genannt; Speichern ist erst ohne Konflikte möglich. Nach dem Speichern gilt die neue Belegung sofort und nach einem Neustart weiter. Tooltips der Fensterknöpfe, der Platzhalter der globalen Suche und das Hamburger-Menü zeigen die aktuelle Belegung.
