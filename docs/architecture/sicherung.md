# Sicherung, Zurückholen, Umzug

Stand: 2026-12-30. Bedienung unter Einstellungen → „Sicherung“.

Einmal am Tag legt das Programm eine Kopie der eigenen Daten in einen Ordner, den der Nutzer wählen kann. Die letzten
zehn bleiben erhalten. Ein Stand lässt sich nach einer Vorschau ganz oder in Teilen zurückholen. Dieselbe Datei nimmt
man mit auf einen anderen Rechner.

## Was ein Stand enthält

Ein Stand ist eine ZIP-Datei: `data/…` mit den Dateien unterhalb des Datenordners (`~/.ai-trader`), `preferences.json`
mit den Einstellungen, die das System aufbewahrt, und `backup.json` mit dem Verzeichnis samt Prüfsummen.

Die Regel in `OwnData` lautet: **Alles unterhalb des Datenordners gehört dazu, außer es ist ausdrücklich ausgenommen.**
Ein neues Feature ist damit von selbst gesichert. Ausgenommen sind

- alles, womit sich etwas öffnen ließe: die Kopplung mit KeePass, Tokens, Schlüsseldateien. Das gilt nach Ort und
  zusätzlich nach Namen (`token`, `secret`, `password`, …, `.kdbx`, `.key`, `.pem`, …). KeePass-Datei und Schlüssel sind
  nie enthalten, und die Seite sagt das.
- was das Programm von selbst wieder bekommt: Kurse, Indexlisten, Seiten der Anbieter, Protokolle. **Ein Feature legt
  solche Dateien in einen Unterordner `cache`**, dann sind sie ausgenommen.
- was nur auf diesem Rechner etwas bedeutet, zum Beispiel der Ordner der Sicherungen.

Von Reihen, die immer länger werden (Trefferlisten der Screener, Firmendaten), kommt nur die neueste Datei jeder Liste
und jedes Monats hinein. Zurückholen fügt dort nur hinzu und nimmt nichts weg.

Welche Art Daten eine Datei ist (`BackupPart`), entscheidet `OwnData.partOf`. Wie viel davon da ist („2 Listen, 25 Werte“),
meldet ein Feature mit `Backups.describe(part, …)`; ohne Meldung steht dort die Zeit der letzten Änderung.

Eine Datei, die das Programm offen hält, lässt sich nicht einfach kopieren. Ihr Besitzer meldet sie bei `LiveFiles` an
und kopiert sie selbst, so wie `H2Warehouse` mit `BACKUP TO`.

## Zurückholen

Im laufenden Programm hält fast jedes Fenster seine Daten im Speicher. Darum tauscht nur ein startendes Programm sie aus:

1. „Zurückholen“ kopiert den Stand nach `<Datenordner>/restore` und schreibt den Auftrag dazu (`PreparedRestore`).
2. Das Programm startet sich selbst neu (`Restart`): Der neue Lauf kommt zuerst hoch, wartet, und erst dann endet der alte.
   Klappt der Neustart nicht, läuft das alte Programm einfach weiter und bittet darum.
3. Der neue Lauf sichert den jetzigen Stand („vor dem Zurückholen“), legt die alten Dateien beiseite und die neuen an
   ihren Platz. Geht dabei etwas schief, kommt alles zurück. Bricht der Strom dazwischen weg, macht der nächste Start weiter.

`BackupDesk.open` muss deshalb vor allem anderen laufen, das den Datenordner oder die Preferences liest
(`AiTraderDesktop.main`).

Der Demo-Modus hat eigene Stände. Er liest und ändert die Preferences nicht, weil er sie mit dem echten Programm teilt.

## Wo was liegt

| Baustein | Aufgabe |
|---|---|
| `application.backup.Backups` (Kern) | Regeln: täglich, zehn Stände, Umzug, was als Nächstes zurückgeholt wird |
| `adapter.local.backup.ZipBackupStore` | die Dateien, Prüfsummen, Einstellungen in `backup.json` |
| `demo.ui.fx.setup.BackupDesk` | der Dienst im laufenden Programm, ein eigener Thread für alles mit Dateien |
| `demo.ui.fx.setup.RestorePreview` | die Vorschau: damals und jetzt nebeneinander |
| `demo.ui.fx.setup.Restart` | Neustart des Programms, so wie es gestartet wurde; `Restart.end()` beendet es auch dann, wenn noch Dialoge offen sind |
| `demo.ui.fx.settings.BackupPage` | die Seite in den Einstellungen |

Tests: `BackupsTest`, `OwnDataTest`, `ZipBackupStoreTest`, `RestartTest`, dazu mit `AITRADER_FX_TEST=1`
`BackupPageTest` und `RestorePreviewTest`.
