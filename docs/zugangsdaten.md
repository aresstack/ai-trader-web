# Zugänge und Schlüssel

Alle Zugänge stehen auf einer Seite: Menü ☰ → Einstellungen → **„Zugänge“**. Zu jedem Anbieter steht dort, wofür er gut
ist, was er kostet und ob er funktioniert.

## So richtest du einen Zugang ein

1. **KeePass koppeln.** Alle Schlüssel liegen in KeePass und nirgends sonst, darum kommt es zuerst. Du brauchst KeePass 2
   und das Plugin KeePassRPC (beide Links stehen auf der Seite): Lege die Datei `KeePassRPC.plgx` in den Ordner `Plugins`
   von KeePass und starte KeePass neu. Dann „Koppeln“ drücken und den Code eingeben, den KeePass zeigt.
2. **Schlüssel holen.** Der Link neben dem Feld öffnet die Seite des Anbieters.
3. **Schlüssel einfügen.** Er wird sofort in KeePass gespeichert und beim Anbieter geprüft. Danach steht dort
   „funktioniert“ oder in einem Satz, was fehlt.

Ist KeePass geschlossen, bleibt ein eingefügter Schlüssel im Feld stehen und wird gespeichert, sobald KeePass offen ist.
Einen vorhandenen Schlüssel ersetzt du über „⋯“ → „Anderen Schlüssel einfügen“.

| Zugang | Wofür | Preis | Eintrag in KeePass |
|---|---|---|---|
| KeePass | bewahrt alle Schlüssel und die Anmeldung auf | kostenlos | |
| comdirect | Kurse, Depot, Orderbuch, Schlagzeilen | mit deinem Depot | frei wählbar, siehe Seite „Anmeldung“ |
| Finnhub | Nachrichten, Zahlentermine, Analysten zu US-Aktien | kostenlos | „Finnhub“ |
| Marketaux | Finanznachrichten mit gemessener Stimmung | 25 Abfragen am Tag kostenlos | „Marketaux“ |
| Finviz Elite | Schlagzeilen und Screener-Treffer ohne Kopieren | 39,50 $ im Monat | „Finviz Elite“ |
| SEC | Insidergeschäfte und Pflichtmeldungen | kostenlos | kein Schlüssel, nur Name und E-Mail-Adresse |
| Argos | öffnet für die Berater den ganzen Artikel | eigener Dienst | „Argos“, nur wenn es eine Anmeldung verlangt |
| OpenRouter | Sprachmodelle der Berater | nach Verbrauch | „OpenRouter“ oder der gewählte Eintrag |
| OpenRouter-Guthaben | zeigt, wie viel Geld noch da ist | kostenlos | „OpenRouter Guthaben“ |

Der erste Schlüssel für OpenRouter wählt auch gleich die empfohlenen Modelle. Das Guthaben braucht einen eigenen
Verwaltungsschlüssel, der nur „Billing: Read Only“ darf; mit ihm lässt sich nichts kaufen.

## Die Zustände

| Anzeige | Bedeutung |
|---|---|
| funktioniert | die letzte Abfrage hat geantwortet |
| fehlt | es ist noch nichts hinterlegt |
| Schlüssel abgelehnt | der Anbieter nimmt ihn nicht an; das Feld für einen neuen ist offen |
| Tageslimit erreicht | morgen geht es weiter |
| KeePass ist zu | der Schlüssel ist da, aber KeePass ist geschlossen |
| ausgeschaltet | du hast den Anbieter selbst ausgeschaltet |
| antwortet nicht | der Anbieter ist gerade nicht erreichbar |

## Für neue Funktionen

- Jeder neue Schlüssel läuft über den Port `AccessKeyVault` (core `application/port`), umgesetzt von `KeePassSecrets`
  (Modul `ai-trader-adapter-keepass`). Im Desktop liefert ihn `demo.ui.fx.connection.AccessKeys.shared()`, Recherche-Funktionen
  finden ihn über `setup.services().find(AccessKeyVault.class)`. Er wird außerhalb des UI-Threads gelesen und steht nie
  in JSON-Dateien, `Preferences`, Logs oder Fehlermeldungen.
- Eine neue Zeile auf der Seite ist ein `Access` (Paket `demo.ui.fx.setup.access`). Ein Anbieter, den das Verzeichnis
  der Datenquellen schon kennt, braucht nur eine Zeile in `DataAccesses`: `SourceAccess` übersetzt seinen Zustand.
- `Accesses` gibt es einmal im laufenden Programm: `context.research().find(Accesses.class)`. `find("finnhub")` liefert
  einen Zugang, `state()` blockiert nie, `check()`, `enter()` und `take()` gehören auf `accesses.worker()`.
- Die Seite öffnet `context.research().find(SettingsWindow.class).ifPresent(s -> s.show(owner, "access"))`.
