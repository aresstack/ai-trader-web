# Legacy-TBMX: Java-Client

Stand: 2026-12-15. Quellen L1–L3 siehe [Analyseübersicht](README.md).

## Start und Transport

Historischer Client: TradeBase MX Client 3.8.90-470, Java 8 (Startlog vom 23.01.2026). Der bestehende AiTrader nutzt den nach regulärer Comdirect-Anmeldung und Sessionfreigabe heruntergeladenen JNLP-Startkontext. Die drei Herstellerbibliotheken sind tbmxclient, tbmxclient-oss und tbmxclient-skin-comdirect.

Die Java-Clientarchitektur trennt Login-, Quote- und Trade-Verbindungen. Im historischen Startlog war die direkte Verbindung deaktiviert; die Socket-Verbindungen wurden über HTTPS-Forwarding hergestellt. Daher ist „TCP“ als Socket-Abstraktion zu verstehen, nicht als Nachweis eines direkten unverschlüsselten Internetzugangs.

| Komponente | Codebefund | Versionsbefund |
|---|---|---|
| LoginNetHandler | Login-Verbindung | Serverprotokoll 5 im Startlog |
| QuoteNetHandler | Socket, optional GZIP, textbasierte Verarbeitung | Client/Server 17 |
| TradeNetHandler | SSLNetHandler | Client/Server 4 |
| QuoteConnector | Separater Toolkit-Connector, Socket, UTF-8-Text | max. implementierte Version 10; nicht mit QuoteNetHandler gleichsetzen |

## Serialisierung

TMsg baut Nachrichten aus Kommando und benannten Feldern auf; Feldtrenner standardmäßig Steuerzeichen 0x02, alternativ Pipe. Gleichheitszeichen trennt Namen und Wert. NetHandler sendet bzw. liest zeilenorientiert. TMsgParser und ByteTMsgParser verarbeiten diese Textstruktur, letzterer direkt auf Byte-Ebene. CmdTokenizer wird für positionsbasierte Quote-/News-/History-Nachrichten verwendet. Zahlen werden als Text gelesen. Es gibt Unterstützung für escaped Byte-Strings.

Protobuf wurde in AiTrader bei der GitHub-Suche nicht gefunden. Im separaten Consorsbank-Projekt sind Common.proto und Protobuf-Buildbezüge vorhanden. Das ist keine Garantie, dass jede Abhängigkeit von AiTrader frei von Protobuf ist.

## Fachliches Modell

- Nachrichten: QuoteConnector.handleNews / handleNewsBody, NewsListener; Nachrichten-ID, Provider-ID, Erstellungs-/Änderungsdatum, Priorität, Produkte, Quelle, Keywords, ISINs, Land, Überschrift, Nachrichtentext.
- Marktdaten: QuoteNetHandler, QSMDProvider, Ticker, L2Tick; Bid/Ask/Last, Level 2 und Abonnements.
- Historie: HistTick, HistAggregate, AbsoluteHistoryRange, HistoryPeriod; Einzelkurse und OHLCV-Aggregate getrennt.
- Handel: TradeNetHandler, Order, OrderExec, OrderState, OrderExpiry; Zustände, Ausführungen und Gültigkeit. Historischer Log zeigt tatsächliche Orderzustandshistorien, wird wegen personenbezogener Finanzdaten nicht übernommen.
- Depot: Portfolio, Account, TradeManagers.

## Fundstellen

Alle Pfade relativ zu app/src/main/java/:
- de/xtpro/toolkit/TMsg.java, TMsgParser.java, bytes/ByteTMsgParser.java
- de/xtpro/clienttoolkit/NetHandler.java
- de/xtpro/toolkit/QuoteConnector.java
- de/xtpro/xtpclient/application/core/net/QuoteNetHandler.java, TradeNetHandler.java

## Offene Punkte

Tatsächlich genutzte Pfade des aktuellen dev-Bootstraps und verbleibende UI-Abhängigkeiten vollständig erfassen. Historisches Log belegt alte Architektur, nicht den heutigen Serverzustand. Die Ursache des beim heutigen Start dauerhaft sichtbaren „Lade Nachrichten…“ ist offen; die einzelne Meldung nach Mitternacht könnte durch die Zeitfilterung erklärt werden.
