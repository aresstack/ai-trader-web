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
- was das Programm selbst gepackt hat (`AiTrader….zip`), egal in welchem Ordner. Sonst enthielte jeder Stand die vorigen.

Eine einzelne Datei über 64 MB bleibt in den täglichen Ständen weg und wird dort genannt. Für Datenbanken (`.mv.db`) gilt
keine Grenze.

Von Reihen, die immer länger werden (Trefferlisten der Screener, Firmendaten), kommt nur die neueste Datei jeder Liste
und jedes Monats hinein. Zurückholen fügt dort nur hinzu und nimmt nichts weg.

Welche Art Daten eine Datei ist (`BackupPart`), entscheidet `OwnData.partOf`. Wie viel davon da ist („2 Listen, 25 Werte“),
meldet ein Feature mit `Backups.describe(part, …)`; ohne Meldung steht dort die Zeit der letzten Änderung.

Eine Datei, die das Programm offen hält, lässt sich nicht einfach kopieren. Ihr Besitzer meldet sie bei `LiveFiles` an
und kopiert sie selbst, so wie `H2Warehouse` mit `BACKUP TO`. An seinem `fingerprint()` erkennt die Vorschau, ob sich
etwas unterscheidet. Zeilen zählen reicht dafür nicht: Zwei Rechner können gleich viele verschiedene haben. Darum gehört
die Zeit des neuesten Eintrags dazu.

## Der Ordner

Zwei Rechner dürfen denselben Ordner benutzen, zum Beispiel auf einem Netzlaufwerk.

- Jeder löscht nur seine eigenen alten Stände, und nur Dateien, deren Namen das Programm vergeben hat. Die Datei für den
  Umzug und alles, was der Nutzer umbenannt hat, bleibt für immer liegen und steht nicht in der Liste.
- Eine Datei entsteht unter einem Namen, den kein anderer benutzt (`….part`), und bekommt ihren richtigen erst, wenn sie
  fertig ist. Unfertige räumt das Programm erst weg, wenn sie älter als ein Tag sind.
- Beim Wechsel in einen anderen Ordner kommen die eigenen Stände mit. Liegt dort schon ein anderer mit demselben Namen,
  bekommt der neue eine Nummer dazu.

## Zurückholen

Im laufenden Programm hält fast jedes Fenster seine Daten im Speicher. Darum tauscht nur ein startendes Programm sie aus:

1. „Zurückholen“ kopiert den Stand nach `<Datenordner>/restore` und schreibt den Auftrag dazu (`PreparedRestore`).
2. Das Programm startet sich selbst neu (`Restart`): Der neue Lauf kommt zuerst hoch, wartet, und erst dann endet der alte.
   Klappt der Neustart nicht, läuft das alte Programm einfach weiter und bittet darum.
3. Der neue Lauf sichert den jetzigen Stand („vor dem Zurückholen“), legt die alten Dateien beiseite und die neuen an
   ihren Platz. Geht dabei etwas schief, kommt alles zurück. Bricht der Strom dazwischen weg, fängt der nächste Start
   wieder beim ursprünglichen Stand an.

Eine alte Datei verschwindet nur, wenn sie im Stand „vor dem Zurückholen“ steckt. Der nimmt deshalb Dateien jeder Größe
auf. Was sich gar nicht lesen lässt, liegt danach unter `backup/<Name des Standes> nicht lesbar`, und die Meldung nennt
den Ordner.

`BackupDesk.open` muss deshalb vor allem anderen laufen, das den Datenordner oder die Preferences liest
(`AiTraderDesktop.main`).

Der Demo-Modus hat eigene Stände. Er liest und ändert die Preferences nicht, weil er sie mit dem echten Programm teilt.

## Nur ein Programm je Datenordner

Zwei laufende Programme auf demselben Datenordner würden sich gegenseitig überschreiben: Jedes hält seine Daten im
Speicher und schreibt ganze Dateien, und die Datenbanken öffnen sich nur für das erste. Darum fragt `AiTraderDesktop.main`
zuerst `RunningCopy.takes`, noch bevor es etwas aus dem Ordner liest.

- Läuft schon eines, holt der zweite Start dessen Fenster nach vorn und endet. Dort steht eine Karte mit „Neu starten“
  (`SecondStart`), denn wer nach einer Aktualisierung startet, will die neue Fassung.
- Ist das Fenster gerade geschlossen worden und das Programm schreibt noch, wartet der neue Start, höchstens zehn Sekunden.
- Antwortet das andere nicht, startet das neue trotzdem. Die Notiz `running.lock` eines abgestürzten Programms hält also
  niemanden auf.

Das laufende Programm schreibt in `running.lock` seine Prozessnummer, seine Startzeit und einen Anschluss, der nur auf
diesem Rechner erreichbar ist. `starting.lock` sorgt dafür, dass zwei Starts im selben Moment nacheinander drankommen.
Beide Dateien kommen in keinen Stand. Der Demo-Modus hat einen eigenen Datenordner und darf neben dem echten Programm laufen.

## Wo was liegt

| Baustein | Aufgabe |
|---|---|
| `application.backup.Backups` (Kern) | Regeln: täglich, zehn Stände, Umzug, was als Nächstes zurückgeholt wird |
| `adapter.local.backup.ZipBackupStore` | die Dateien, Prüfsummen, Einstellungen in `backup.json` |
| `demo.ui.fx.setup.BackupDesk` | der Dienst im laufenden Programm, ein eigener Thread für alles mit Dateien |
| `demo.ui.fx.setup.RestorePreview` | die Vorschau: damals und jetzt nebeneinander |
| `demo.ui.fx.setup.Restart` | Neustart des Programms, so wie es gestartet wurde; `Restart.end()` beendet es auch dann, wenn noch Dialoge offen sind |
| `demo.ui.fx.setup.RunningCopy` | je Datenordner nur ein laufendes Programm |
| `demo.ui.fx.settings.BackupPage` | die Seite in den Einstellungen |

Tests: `BackupsTest`, `OwnDataTest`, `ZipBackupStoreTest`, `RestartTest`, `RunningCopyTest`, dazu mit `AITRADER_FX_TEST=1`
`BackupPageTest` und `RestorePreviewTest`.
