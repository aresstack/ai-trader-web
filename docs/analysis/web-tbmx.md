# Web-TBMX: Befunde aus Angular-Client

Stand: 2026-12-15. Quellen W1–W3 siehe [Analyseübersicht](README.md).

## Beobachtete Anwendung

Web-ProTrader unter protrader.comdirect.de/ptr/, Angular laut DOM 22.2.3. Dynamisch geladene JavaScript-Chunks. TBMX-Präfix in UI-Komponenten, Angular CDK Virtual Scrolling in Nachrichtenliste. Hauptbundle main.db9aada47c70ba74.js (ca. 3,27 Mio. Zeichen). OAuth-Weiterleitung im normalen Browser-Login beobachtet. Keine eigenständige Anmeldung implementiert.

## Kommunikationsarchitektur

Statischer Codebefund: WebSocket, angeforderte Protokollversion 79, binaryType arraybuffer. Eingehende Strings werden direkt verarbeitet, ArrayBuffer mittels TextDecoder in Text umgewandelt. Daraus folgt kein rein binäres Serialisierungsformat. Shared-Worker-bezogene Verbindungskomponenten, Subscription-IDs, einmalige und fortlaufende Abfragen, Delta-Updates auf Strings und Latenzmessung sind erkennbar. handleSubscriptionNext unterscheidet rawString, number und json (JSON.parse). Kein Nachweis von Protobuf, STOMP oder SignalR als eigentlichem TBMX-Protokoll.

Transport und fachliche Payload sind getrennt zu betrachten. Das alte Tag-/Token-Format ist nicht automatisch mit dem Web-Format identisch oder inkompatibel. Bei Nachrichten ist ein JSON-basiertes Modell im Web-Client belegt; der Nachrichtentext bleibt String. Serverinterne gemeinsame Modelle oder ein vorgeschaltetes Gateway sind Hypothesen.

## Fachlicher Schnittstellenkatalog

Im Hauptbundle sichtbare Typen, keine offiziell dokumentierten API-Endpunkte. Die Aufzählung dokumentiert Clientfähigkeiten, nicht die Berechtigung oder Funktionsfähigkeit eines Drittclients.

| Bereich | Typen |
|---|---|
| News | newsItem, newsItems, newsBody |
| Suche | simpleSearch, searchInstrument |
| Instrumente | instrument, instrumentExchange |
| Kurse | ticker, currencySpot |
| Historie | tickHistory, aggregateHistory |
| Depot/Konto | portfolio, cash, accountIds |
| Orders | order, orders, top2Orders |
| Order-Lebenszyklus | simpleCreateOrder, confirmOrder, changeOrder, cancelOrder |
| Handelsplätze | tradeExchanges, tradeExchangeIds, bestInstrumentExchange |
| Kursüberwachung | monitor, monitorIds, noticeCaps |
| Benachrichtigungen | notice, noticeIds, noticeCounts |
| Sonstige | costs, availableSize, settings, refresh |

## Fachlicher Vertrag: aktueller Kenntnisstand

Aus Methodennamen und den im Client gebildeten Objekten abgeleitete fachliche Eingabekonzepte (keine vollständige Wire-Spezifikation). Die Nachrichtenliste akzeptiert Filter, darunter instrumentIds. Nachrichtenartikel werden getrennt von Metadaten verarbeitet. Instrumentensuche unterstützt Text, Instrumenttypen, Filter und Paginierung. Kurse unterstützen Markttiefe und Tagesstatistik. Historische Daten unterscheiden Zeitraum, Limit und Aggregationsperiode. Rückgaben für diese lesenden Bereiche werden überwiegend als JSON behandelt; Nachrichtentexte als String, Wechselkurse als Zahl.

In den Nachrichtendarstellungen wurden headline, modifiedTime, sourceId, countryIds und instrumentIds gesehen. Ihre genaue Semantik, ID-Formate, Pflichtfelder, Nullwerte und vollständige Schemas sind offen.

## Grenzen

Statische Clientanalyse und UI-Beobachtung sind kein Nachweis eines offiziell unterstützten externen Zugangs. Keine eigenen Handelsanfragen, keine Live-Ordertests, keine Übernahme von Sitzungsgeheimnissen. Vollständige Antwortschemata, Fehlerverhalten, Authentifizierungsvertrag und Nutzungsrechte müssen über unterstützte Schnittstellen bzw. Herstellerunterlagen geklärt werden. 
