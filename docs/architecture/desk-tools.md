# Werkzeuge des Arbeitsplatzes und MCP-Server

Stand: 2026-12-30.

## Zweck

Ein Assistent soll den Arbeitsplatz sehen und später bedienen können, ohne dass er Sonderwege in die
Oberfläche bekommt. Dafür gibt es genau einen Zugang: Werkzeuge. Ein Werkzeug hat einen Namen, eine
Beschreibung, Parameter und liefert Text oder ein Bild. Berater innerhalb der Anwendung und Agenten von
außen (über MCP) benutzen dieselben Werkzeuge; was nicht als Werkzeug angemeldet ist, kann kein Assistent.

## Aufbau

| Teil | Ort | Aufgabe |
|---|---|---|
| `DeskTool`, `DeskToolResult`, `DeskToolbox` | `ai-trader-core`, `application.tools` | Beschreibung und Verzeichnis der Werkzeuge; kennt weder JavaFX noch MCP |
| `ToolTopic`, `ToolOffer` | ebenda | Worum es bei einer Gruppe von Werkzeugen geht, und welche ein Modell gerade hat |
| `Discretion` | ebenda | Was kein Werkzeug sagt: die Nummern der Depots bei der Bank |
| `AdvisorTools` | `ai-trader-core`, `application.advisors` | Wählt für jede Antwort die passenden Themen |
| `McpDeskServer` | `ai-trader-adapter-mcp` | Bietet die Werkzeuge als MCP-Server an (Solon AI MCP 3.10.1, Streamable HTTP) |
| `DeskTools` | `ai-trader-desktop`, `demo.ui.fx.assistant` | Die Werkzeuge der Oberfläche |
| `DeskServer` | ebenda | Startet den Server bei einem normalen Programmstart |

## Werkzeuge

| Name | Parameter | Ergebnis |
|---|---|---|
| `desk_screenshot` | `max_width` (optional, Vorgabe 1400) | Bild des Fensters, wie der Nutzer es sieht |
| `desk_state` | – | Fenster, Perspektiven und die Fenster der aktiven Perspektive mit Platz und Auswahl, als JSON |

`desk_state` nennt zu jedem Fenster mit Instrument unter `link`, woher es das hat: „verknüpft“, „Gruppe Gelb“ oder „unverknüpft“
([Verknüpfung der Fenster](workspace-and-commands.md#verknüpfung-der-fenster)); `pickedInList` ist die letzte Wahl in einer Liste.

Beide sehen nur hin. Es gibt kein Werkzeug, das eine Order berührt. Die übrigen Werkzeuge für die Fenster beschreibt
[Berater zeigen im Programm](berater-praesentation.md).

## Parameter

Ein Parameter ist Text, Zahl, ja/nein oder eine Liste gleich gebauter Einträge (`DeskTool.Parameter.list`), etwa die Schritte
von `view_steps`. `ToolSchema.of(tool)` macht daraus das JSON-Schema für beide Wege, für die Modelle im Programm und für den
MCP-Server; eine Liste kommt beim Werkzeug als `List<Map<String, Object>>` an. Manche Modelle schreiben sie als JSON-Text,
ein Werkzeug mit Liste nimmt deshalb beides.

Ein Aufruf geht immer über `DeskTool.call`. Fehlt genau eine nötige Angabe und kam genau eine unbekannte, ist diese gemeint
(`window` statt `panel`). Fehlt sonst etwas, sagt der Fehler, was das Werkzeug nimmt; eine überzählige Angabe steht als Hinweis
unter dem Ergebnis.

Heißt ein Textparameter `isin`, nimmt das Werkzeug auch den Namen oder die WKN: `IsinByName` macht vor dem Aufruf die ISIN
daraus (`DeskToolbox.isinByName`). Kennt das Programm den Namen nicht, bekommt das Werkzeug ihn, wie er kam; passen mehrere
Wertpapiere, sagt der Fehler, welche.

## Was kein Werkzeug sagt

Die Depotnummer der Bank steht im Depot- und im Orderfenster und in der Statusleiste. Ein Sprachmodell braucht sie nicht, und
was ein Werkzeug einmal gesagt hat, ist draußen. Deshalb geht jede Antwort eines Werkzeugs durch `Discretion`, gleich wer es
geschrieben hat und ob ein Berater im Programm fragt oder jemand über MCP:

- Im Text steht statt der Nummer „Depot …678“, auch in Fehlermeldungen. Auf dem Bild von `desk_screenshot` ist sie grau
  abgedeckt; wer ein anderes Werkzeug mit Bild schreibt, fragt `toolbox.discretion().in(text)`.
- Schickt ein Modell „Depot …678“ zurück, etwa um das Depot umzuschalten, bekommt das Werkzeug die richtige Nummer. Mitten in
  einem Satz bleibt der Ersatz stehen, damit eine Notiz des Beraters die Nummer nicht weiterträgt.
- Bekannt gibt die Nummern `DataTools.keepDepotNumbers`. Übungskonten sind keine und heißen, wie der Nutzer sie nennt.

Weiteres dieser Art kommt mit `toolbox.discretion().keep("Konto", nummer)` dazu.

## Themen: nicht alle Werkzeuge auf einmal

Die Beschreibungen aller Werkzeuge gehen bei jedem Schritt einer Antwort an das Modell. Bei über 100 Werkzeugen sind das 76.000
Zeichen: Das kostet Zeit und Geld, und kleine Modelle greifen dann öfter daneben. Ein Berater hat deshalb immer nur die
Werkzeuge, um die es gerade geht, zusammen etwa 20.000 bis 31.000 Zeichen.

Das erste Wort eines Namens ist sein Thema: `chart_draw` gehört zu `chart`. Für jede Antwort wählt `AdvisorTools`:

1. Themen, von denen der Auftrag des Beraters (`AdvisorBrief`) ein Werkzeug nennt, etwa `view_…`, `market_quote`, `data_…`.
2. Das eigene Fach: Politik `world`, Handel `plan`, Forschung `python` und `evidence`.
3. Was das Gespräch zuletzt benutzt hat (zwei Themen).
4. Worauf die Worte des Nutzers deuten (drei Themen). Bei einem kurzen „Ja, mach das“ zählt der Schluss der letzten Antwort.

Jedes andere Thema öffnet das Modell selbst mit `tools_open(topics)`; dessen Beschreibung nennt alle mit einem Satz. Die
Antwort bringt die Anleitung mit, die Werkzeuge stehen ab dem nächsten Schritt in der Liste (`ToolOffer`). Ruft ein Modell ein
Werkzeug, dessen Thema noch zu ist, läuft es trotzdem. Wer ein Fenster öffnet oder liest, das so heißt wie ein Thema (Chart,
Weltkugel, Whiteboard), bekommt dessen Werkzeuge dazu.

Ein Assistent von außen (MCP) sieht weiterhin alle Werkzeuge auf einmal.

### Ein neues Werkzeug

Neben der Anmeldung steht, worum es geht:

```java
toolbox.topic(ToolTopic.of("alarm",
        "alarms and reminders: tell the user when a price …",       // danach wählt das Modell das Thema, englisch, ein Satz
        "Will der Nutzer Bescheid bekommen, setzt du den Alarm …",  // Anleitung an den Berater, deutsch; leer, wenn die Werkzeuge genügen
        "alarm", "bescheid", "erinner", "benachrichtig"));          // Worte des Nutzers, die es öffnen
toolbox.register(new DeskTool("alarm_list", …));
```

- Sätze zu einem Werkzeug gehören in die Anleitung des Themas, nicht in `AdvisorBrief`. Was dort steht, bekommt jeder Berater
  bei jeder Antwort, und jedes Werkzeug, das der Auftrag nennt, ist immer offen.
- Zwei Features können dasselbe Thema beschreiben, das zweite ergänzt das erste.
- Ohne Beschreibung läuft ein Werkzeug zwar, aber nur das Wort des Themas selbst öffnet es, und bei einer gewöhnlichen Frage
  fehlt es dem Berater. `DeskToolbox.undescribed()` nennt solche Themen, und `EveryWindowTest` lässt keines durch.
- Ein Wort bis drei Buchstaben muss allein stehen (`rsi`), ein längeres zählt auch im Inneren (`muster` in Umkehrmuster). Mit
  `=` davor muss auch ein längeres allein stehen: `=schein` meint den Schein, nicht „wahrscheinlich“.
- Ein Stern steht für irgendein Wort: `wie * ich` passt auf „Wie gebe ich eine Order auf?“ und „Wie finde ich …“. Kleine Wörter
  dazwischen zählen nicht: `was ist ein` passt auch auf „Was ist denn eigentlich ein Put?“.
- `AdvisorQuestionsTest` prüft am ganzen Programm rund sechzig Fragen, so wie man sie sagt, und welches Thema jede öffnen muss.
  Wer Werkzeuge für ein neues Thema bringt, schreibt dort zwei oder drei Fragen dazu. Eine Antwort öffnet höchstens drei Themen
  nach den Worten; wird der Test rot, hat ein neues Wort ein anderes Thema verdrängt.

## Server

- Lauscht nur auf `127.0.0.1`, Vorgabe Port 47821 (`-Daitrader.mcp.port=<n>`). Ist der Port belegt, zum Beispiel durch
  ein zweites Programm, läuft die Anwendung ohne den Server; im Protokoll steht „MCP-Server nicht gestartet“.
- Die Adresse endet auf ein Token, das einmal erzeugt und im Datenverzeichnis abgelegt wird
  (`~/.ai-trader/mcp-token.txt`). Die vollständige Adresse steht in `~/.ai-trader/mcp-endpoint.txt`
  und bleibt über Neustarts gleich.
- Startet nur über den Programmeinstieg `AiTraderDesktop`, nicht im Smoke-Test und nicht in Tests,
  die die Anwendung selbst zusammenbauen. `-Daitrader.mcp=off` schaltet ihn ab.
- Ist der Port belegt, läuft die Anwendung ohne Server weiter; der Grund steht auf stderr.
- Beim Beenden werden auch die Arbeits-Threads von Solon gestoppt, sonst bliebe der Prozess nach
  dem Schließen des Fensters stehen (Befund aus AskAI, dort `SolonMcpServerRuntime`).

## Aufruf von der Kommandozeile

`tools\desk.ps1` ruft ein Werkzeug der laufenden Anwendung auf und gibt das Ergebnis aus. Das ist
der Weg für alle, die eine Shell auf dem Rechner haben, also auch für einen Agenten, der über die
IDE arbeitet:

```
tools\desk.ps1                                  Werkzeuge auflisten
tools\desk.ps1 desk_state                       Zustand als JSON
tools\desk.ps1 desk_screenshot max_width=1400   schreibt build\desk\desk_screenshot.png
```

Argumente sind `name=wert`-Paare. Bilder landen unter `build\desk\`, der Pfad wird ausgegeben.
Rückgabewert 1, wenn die Anwendung nicht läuft oder das Werkzeug einen Fehler meldet.

## Einbindung in Pyloros

Ein Eintrag unter `servers` in der `mcp.json`, die Pyloros liest, reicht die Werkzeuge an entfernte
Assistenten weiter (`"aitrader": { "type": "http", "url": "<Inhalt von mcp-endpoint.txt>" }`).
Zwei Befunde vom 24.12.2026:

- Pyloros verbindet sich nur beim eigenen Start; die Anwendung muss vorher laufen.
- In einer Claude-Sitzung kamen von Pyloros genau 250 Werkzeuge an, vor und nach dem Eintrag; die
  beiden neuen fehlten, obwohl der Connector sie anzeigte. Vermutet wird eine Obergrenze je
  Connector. Solange Pyloros mehr Werkzeuge anbietet, ist die Kommandozeile der verlässliche Weg.
