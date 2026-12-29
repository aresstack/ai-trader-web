# Zugangsdaten und Schlüssel

Stand 22.12.2026.

Alle Zugangsdaten der Anwendung liegen in KeePass. In Einstellungsdateien steht höchstens der
Titel des KeePass-Eintrags, nie der Schlüssel selbst.

| Zugang | KeePass-Eintrag | Eingestellt unter |
|---|---|---|
| comdirect-Anmeldung | frei wählbar, Adresse des Eintrags muss comdirect sein | Einstellungen → „Anmeldung / KeePass“ |
| Finviz-Export (nur Elite) | Vorgabe „Finviz Elite“, Token als Passwort | Marktübersicht → Screener → Profil → „Finviz-Exportzugang …“ |

Weitere Schlüssel gibt es derzeit nicht: Die SEC-Meldungen und die übrigen öffentlichen Quellen
brauchen keinen, die Verbindung zu comdirect läuft über die angemeldete Sitzung.

## So funktioniert es

- Die Kopplung mit KeePass (KeePassRPC) richtest du einmal unter Einstellungen →
  „Anmeldung / KeePass“ ein. Alle Schlüssel nutzen diese Kopplung; ein eigener Dialog erscheint
  dafür nicht.
- Einen Schlüssel trägst du entweder im jeweiligen Dialog ein, dann legt der Trader den Eintrag in
  KeePass an, oder du legst den Eintrag selbst in KeePass an und nennst im Dialog nur den Titel.
- Ist KeePass nicht gekoppelt oder die Datenbank gesperrt, wird nichts gespeichert und der Dialog
  sagt es. Die Funktion arbeitet dann ohne Schlüssel weiter, der Screener zum Beispiel im
  manuellen Modus.
- Ein Finviz-Token aus einer früheren Version, das noch in `finviz-access.json` stand, wandert
  beim nächsten Start nach KeePass und wird aus der Datei entfernt. Ist KeePass dann nicht
  erreichbar, wird es nur entfernt und muss neu eingetragen werden.

## Für neue Funktionen

Jeder neue Schlüssel läuft über den Port `AccessKeyVault` (core `application/port`), umgesetzt von
`KeePassSecrets` (Modul `ai-trader-adapter-keepass`). Im Desktop liefert ihn
`demo.ui.fx.connection.AccessKeys.shared()`, Recherche-Funktionen finden ihn über
`setup.services().find(AccessKeyVault.class)`. Die Funktion speichert nur den Titel des Eintrags
und liest den Schlüssel außerhalb des UI-Threads. Schlüssel gehören nicht in JSON-Dateien,
`Preferences`, Logs oder Fehlermeldungen.

## Guthaben bei OpenRouter

Das Guthaben in der Titelleiste des Beraterfensters fragt OpenRouter mit einem eigenen Verwaltungsschlüssel ab
(`GET /api/v1/credits`); der Schlüssel für die Modelle wird dort abgewiesen. Er liegt im KeePass-Eintrag
„OpenRouter Guthaben“ und braucht nur das Recht „Billing: Read Only“. Ein Klick auf den Strich in der Titelleiste
führt zur Seite, auf der OpenRouter ihn anlegt, und legt ihn nach einer Probe in KeePass ab.
