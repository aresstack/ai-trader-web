# hermes-speech

Unveränderte Kopie der Sprachbibliothek aus [aresstack/hermes](https://github.com/aresstack/hermes), Modul
`hermes-speech` (`src/main` und `src/test`, Pakete `com.aresstack.hermes.speech` und
`com.aresstack.enterpriseai.speech`). Mit ihr hört und spricht das Programm selbst: Piper-Stimmen, die
Sprachgeneratoren Orpheus und Qwen, Whisper und das freie Gespräch laufen im Programm und in Hilfsprogrammen, die es
selbst startet und beendet. Ein Dienst oder der Webserver muss dafür nicht laufen.

Der Hermes-Server (Modul `hermes-server` dort) ist eine zweite Anwendung derselben Bibliothek, für Assistenten von
außen. Beide teilen sich den Ordner `~/.hermes`: Stimmen und Modelle, die einer geladen hat, nutzt der andere mit.

Der genaue Upstream-Commit steht in der ersten Zeile von [`UPSTREAM.sha256`](UPSTREAM.sha256).

## Unverändertheit

`verifyUpstreamCopy` hängt an `check` und vergleicht jede Datei unter `src/` mit `UPSTREAM.sha256` (Zeilenenden
zählen nicht). Änderungen gehören nach aresstack/hermes und kommen von dort zurück:

```bash
hermes-speech/sync-from-upstream.sh <commit|tag|branch>          # klont aresstack/hermes
HERMES_DIR=../hermes hermes-speech/sync-from-upstream.sh main    # liest einen vorhandenen Checkout
```

`build.gradle` in diesem Ordner gehört zu diesem Projekt, nicht zur Kopie: es nennt dieselben Abhängigkeiten wie das
Upstream-Modul. Ändert sich dort eine Abhängigkeit, wird sie hier nachgezogen.

Sobald `com.aresstack:hermes-speech` auf Maven Central liegt, ersetzt eine Zeile in
`ai-trader-adapter-hermes/build.gradle` diese Kopie.
