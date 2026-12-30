# Werkzeuge des Arbeitsplatzes und MCP-Server

Stand: 2026-12-24.

## Zweck

Ein Assistent soll den Arbeitsplatz sehen und später bedienen können, ohne dass er Sonderwege in die
Oberfläche bekommt. Dafür gibt es genau einen Zugang: Werkzeuge. Ein Werkzeug hat einen Namen, eine
Beschreibung, Parameter und liefert Text oder ein Bild. Berater innerhalb der Anwendung und Agenten von
außen (über MCP) benutzen dieselben Werkzeuge; was nicht als Werkzeug angemeldet ist, kann kein Assistent.

## Aufbau

| Teil | Ort | Aufgabe |
|---|---|---|
| `DeskTool`, `DeskToolResult`, `DeskToolbox` | `ai-trader-core`, `application.tools` | Beschreibung und Verzeichnis der Werkzeuge; kennt weder JavaFX noch MCP |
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

## Nächste Schritte

- Sprechen und Zuhören als Werkzeuge (Piper-Stimmen, Whisper).
- Werkzeuge, die etwas tun: Perspektive wechseln, Instrument auswählen, Land auf der Weltkugel wählen.
- Berater in der Anwendung mit eigenem Modell auf demselben Verzeichnis.
