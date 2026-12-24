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

Beide sehen nur hin. Es gibt kein Werkzeug, das eine Order berührt.

## Server

- Lauscht nur auf `127.0.0.1`, Vorgabe Port 47821 (`-Daitrader.mcp.port=<n>`).
- Die Adresse endet auf ein Token, das einmal erzeugt und im Datenverzeichnis abgelegt wird
  (`~/.ai-trader/mcp-token.txt`). Die vollständige Adresse steht in `~/.ai-trader/mcp-endpoint.txt`
  und bleibt über Neustarts gleich.
- Startet nur über den Programmeinstieg `AiTraderDesktop`, nicht im Smoke-Test und nicht in Tests,
  die die Anwendung selbst zusammenbauen. `-Daitrader.mcp=off` schaltet ihn ab.
- Ist der Port belegt, läuft die Anwendung ohne Server weiter; der Grund steht auf stderr.
- Beim Beenden werden auch die Arbeits-Threads von Solon gestoppt, sonst bliebe der Prozess nach
  dem Schließen des Fensters stehen (Befund aus AskAI, dort `SolonMcpServerRuntime`).

## Einbindung in Pyloros

In der `mcp.json`, die Pyloros liest, einen Eintrag unter `servers` ergänzen und Pyloros neu starten:

```json
"aitrader": {
  "type": "http",
  "url": "<Inhalt von ~/.ai-trader/mcp-endpoint.txt>"
}
```

## Nächste Schritte

- Sprechen und Zuhören als Werkzeuge (Piper-Stimmen, Whisper).
- Werkzeuge, die etwas tun: Perspektive wechseln, Instrument auswählen, Land auf der Weltkugel wählen.
- Berater in der Anwendung mit eigenem Modell auf demselben Verzeichnis.
