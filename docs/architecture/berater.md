# Berater: der Stab im KI-Assistenten

Stand: 24.12.2026.

## Bild

Wie die Berater eines Strategiespiels: Jeder hat ein Gebiet, ein Bild und sein eigenes Gespräch.
Man schreibt ihm oder nimmt den Hörer ab und spricht mit ihm wie am Telefon.

| Berater | Gebiet | Wer antwortet |
|---|---|---|
| Politik | Weltgeschehen, Risiken, Lieferketten | die gewählten Sprachmodelle |
| Handel | Märkte, Branchen, einzelne Werte | die gewählten Sprachmodelle |
| Forschung | baut das Programm weiter; später eigene Auswertungen in Python (GraalPy) | die Sprachmodelle, oder Claude, wenn der Schalter gesetzt ist |

## Aufbau

- Kern, `application.advisors`: `Advisor`, `AdvisorDesk` (die Gespräche), `AdvisorModel` (Port zum
  Sprachmodell), `AdvisorReplies` (lässt antworten, meldet den wachsenden Entwurf), `AdvisorVoice`
  und `AdvisorCall` (das gesprochene Gespräch), `OutsideWork` und `AdvisorWorker` (Arbeit, die
  nach außen geht).
- `ai-trader-adapter-models`: jeder Dienst mit OpenAI-Protokoll (OpenRouter, Ollama). Die Leitung
  ist der Anbieter aus AskAI, mit seinen Paketen übernommen.
- `ai-trader-adapter-hermes`: Ohr und Stimme über Hermes auf demselben Rechner.
- Oberfläche: `demo.ui.fx.tool.AssistantTool`, `demo.ui.fx.assistant`.

## Zwei Modelle

Ein schnelles Modell führt das Gespräch. Was gründliches Nachdenken braucht, gibt es über das
Werkzeug `gruendlich_pruefen` an das große Modell, sagt vorher einen kurzen Satz und gibt das
Ergebnis in eigenen Worten wieder. Einstellungen hinter dem Zahnrad; der Schlüssel liegt nur in
KeePass.

Beide Modelle haben noch keine Daten: keine Kurse, keine Meldungen, kein Depot. Die Berater sind
angewiesen, das zu sagen. Der nächste Schritt für den Stab sind Werkzeuge dafür.

## Claude als Forschungsberater

Ist „Forschungsberater: die Arbeit an Claude übergeben“ gesetzt, antwortet kein Modell. Was der
Nutzer sagt, wartet als Aufgabe (`OutsideWork`), bis Claude sie über die Werkzeuge des Programms
abholt (`work_wait`) und beantwortet (`work_done`); die Antwort wird wörtlich weitergegeben und im
Gespräch vorgelesen. Dauert sie länger als vier Sekunden, hört der Nutzer vorher „Einen Moment.“.

Claude wird nicht gerufen. Er antwortet nur, solange er in seinem Chat gerade arbeitet und nach
Aufgaben fragt. Antwortet drei Minuten lang niemand, sagt der Berater genau das. Kein Modell
springt ein; das hat der Nutzer ausdrücklich so verlangt.

Zwei Fassungen davor sind im Gespräch durchgefallen: Das schnelle Modell sollte entscheiden, was
es weitergibt, und antwortete selbst, es könne nicht durchstellen. Dann sagte es nur einen Satz
dazwischen, und zwei Stimmen nacheinander wirkten seltsam.

## Gespräch am Telefon

Der Hörer neben dem Zahnrad startet `AdvisorCall`: zuhören, antworten, wieder zuhören, bis einer
auflegt. Die Antwort wird gesprochen, während sie entsteht: Hermes spricht jeden Satz, sobald er
vollständig ist (`POST /local/speak` mit wachsendem Text), und berechnet den nächsten im Voraus.
Nach drei Runden ohne ein Wort legt der Berater auf.

Noch offen:

- **Ins Wort fallen.** Während der Berater spricht, ist das Mikrofon zu. Über Lautsprecher braucht
  es dafür eine Echo-Unterdrückung; in AskAIs Audio-Pipeline (`audio-dsp`) fehlt ein solcher
  Baustein noch. Die Stimme erzeugen wir selbst, das Referenzsignal ist also bekannt. Wie gut es
  wirkt, ist an den Lautsprechern des Nutzers zu messen und vorzuspielen.
- Whisper hängt bei Stille am Ende gelegentlich ein „Vielen Dank“ an.

## Hermes

Eigener Dienst (`aresstack/hermes`). Für Programme auf demselben Rechner gibt es den Eingang
`/local` mit einem Token aus `~/.hermes/local-token.txt`, das bei jedem Start neu ist. Anfragen,
die über den Webserver kommen, werden abgewiesen (geprüft: 403).
