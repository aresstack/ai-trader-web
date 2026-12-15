# Analyseübersicht

Stand: 2026-12-15.

## Ziel und Methode

Fachliche Use Cases und Datenstrukturen des alten Java-ProTraders mit der neuen Angular-Anwendung vergleichen. Nicht die Herstelleroberfläche nachbauen, sondern ein eigenes Fachmodell und stabile Adaptergrenzen entwickeln. Transport, Framing, Serialisierung, fachliches Modell und serverinterne Implementierung getrennt betrachten.

## Quellen

| ID | Quelle | Stand |
|---|---|---|
| L1 | AiTrader dev, de5b12e07fa846ea95650afc1395264994e6c3ac; Java-Klassen unter app/src/main/java/de/xtpro | April 2026 |
| L2 | Historisches startup_log.txt, TradeBase MX Client 3.8.90-470, Java 8; nur abstrahierte Befunde | 2026-01-23 |
| L3 | Projektunterlagen Quellen.docx und JNLP-Beschreibung; keine Sitzungsdaten übernehmen | Januar 2026 |
| W1 | Argos, regulär angemeldete Webanwendung auf protrader.comdirect.de/ptr/; statische Analyse der geladenen JavaScript-Ressourcen | 2026-12-15 |
| W2 | main.db9aada47c70ba74.js, ca. 3,27 Mio. Zeichen | 2026-12-15 |
| W3 | 3839.62f89b56f4295ac7.js und 8344.9f3d13d6cdcddb80.js (Nachrichtenansichten) | 2026-12-15 |
| C1 | Separates Consorsbank-Forschungsprojekt, Suchtreffer Common.proto und build.gradle | 2026-12-15 |

Java-Quellen: bisheriges, nicht öffentliches AiTrader-Repository (dev); Herstellerquellen werden hier nicht veröffentlicht.
Hersteller: [tick Trading Software](https://www.tick-ts.de/). Separate offizielle Comdirect-Brokerage-API als Alternative prüfen.

## Evidenzstufen

- **Codebefund:** statisch im untersuchten Client sichtbar.
- **Laufzeitbefund:** im Browser oder historischen Log beobachtet.
- **Hypothese:** plausible, nicht verifizierte Erklärung.
- **Entwurf:** zukünftige AiTrader-Entscheidung, noch nicht implementiert.

Weder eigenständige Web-API-Verbindung noch tatsächliche WebSocket-Payloads wurden bislang systematisch getestet. Keine Aussage über die interne Serverarchitektur oder Zulässigkeit eines alternativen Clients ableiten. Die Untersuchung dient zunächst der fachlichen Modellierung und der Planung einer unterstützten Integration.
