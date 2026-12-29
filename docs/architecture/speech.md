# Sprache der Berater

Die Berater sprechen und hören im Programm selbst. Es muss nichts daneben laufen: kein Hermes-Dienst und kein
Webserver. Der Webserver ist nur dafür da, dass Assistenten von außen (Claude, ChatGPT) das Programm erreichen.

| Teil | Wo | Aufgabe |
| --- | --- | --- |
| `Speech`, `Voices`, `Ear` | `hermes-speech` | Die Sprachbibliothek aus aresstack/hermes, unveränderte Kopie (`hermes-speech/UPSTREAM.md`). |
| `HermesSpeech` | `ai-trader-adapter-hermes` | Setzt `AdvisorVoice` und `VoiceGenerators` mit der Bibliothek um. |
| `AdvisorVoice` | `ai-trader-core` | Die Naht: zuhören, freies Gespräch, sprechen, Satz melden. |
| `Staff` | `ai-trader-desktop` | Hält die eine `HermesSpeech` des Programms und wärmt sie beim Start vor. |

## Ablauf

- Beim Programmstart wird nichts geöffnet. `Staff.install` ruft `warmUp()`: Was schon auf dem Rechner liegt, lädt im
  Hintergrund, vor allem die Erkennung auf der Grafikkarte (bis zu einer Minute nach ihrem Start). Geladen aus dem
  Netz wird dabei nichts.
- Der erste Satz bereitet die Stimmen vor, das erste Zuhören die Erkennung. Fehlt dann etwas auf dem Rechner, holt
  die Bibliothek es im Hintergrund, wie Hermes es tut. Orpheus und Qwen lädt nur der Nutzer selbst im Dialog
  „Stimmen der Berater“.
- Beim Beenden schließt ein Shutdown-Hook die Bibliothek: Piper, die Erkennung und ein geladener Generator enden.
- Ordner: `~/.hermes`, derselbe wie beim Hermes-Dienst. Stimmen und Modelle werden also nicht doppelt geladen.
  Laufen Programm und Hermes-Dienst gleichzeitig, hält jeder seine eigene Erkennung im Grafikspeicher (je etwa
  3 GB).

## Startoptionen

Die Erkennung auf dem Prozessor (Ersatz, solange die Grafikkarte nicht bereit ist) braucht
`--add-modules=jdk.incubator.vector`. Der Launcher und `.run/AiTrader.run.xml` setzen die Option.

## Tests

Tests des Desktops laufen mit `-Daitrader.speech=off`: Dann spricht, hört und lädt nichts.
