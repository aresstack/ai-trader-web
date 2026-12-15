# Laufzeitnachweis: Nachrichten über vorhandenen WebTrader-Connector

Stand: 2026-12-15. Nutzer hat sich regulär im Argos-Browser beim WebTrader angemeldet. Aktiver Arbeitsbereich PT - Mein Depot. Quellen main.db9aada47c70ba74.js und NewsWidget 8344.9f3d13d6cdcddb80.js. Kein eigenständiger Login, keine Zugangsdaten erhoben, keine Handelsaktion, keine dauerhaften Änderungen.

## Ergebnis

1. DOM-Inspektion: neun gerenderte Nachrichtenzeilen, virtuelle Tabelle. DOM-Auslesen ist daher kein vollständiger Nachrichtenabruf.
2. Statischer Widget-Code bestätigt newsItems$ als reaktiven Datenstrom, der den ausgewählten Instrumentfilter an den vorhandenen Connector weitergibt und lastValue projiziert.
3. Über den vorhandenen Angular-Laufzeitkontext wurde ausschließlich die Instanz des NewsWidget identifiziert (app-news-widget). Die öffentliche Angular-Debug-Hilfe window.ng.getComponent war in dieser Produktionsversion nicht vorhanden. Der temporäre Laufzeitzugriff ist versionsabhängig und keine unterstützte Integrationsschnittstelle.
4. Eine zeitlich begrenzte zusätzliche Subscription des Widget-Observables lieferte 2095 Nachrichtendatensätze. Nach Empfang wurde die Subscription beendet.
5. Ein zweiter lesender Aufruf des bereits vorhandenen Connector-Service für Nachrichten ohne Instrumentfilter lieferte ebenfalls 2095 Datensätze. Die Subscription wurde danach beendet. Keine Änderung der sichtbaren Filter, des Kontos oder der Anwendungseinstellungen.

## Tatsächlich beobachtetes Laufzeitmodell

| Feld | JavaScript-Typ |
|---|---|
| id | string |
| createdTime | number |
| modifiedTime | number |
| headline | string |
| providerId | string |
| sourceId | string |
| instrumentIds | array |
| countryIds | array |

Der Connector liefert ein Objekt mit receivedInstant und lastValue. lastValue ist eine Liste der Nachrichtendatensätze. Die modifiedTime-Werte sind als Unix-Epoch-Millisekunden interpretierbar; beobachtete Spanne 2026-12-05T03:00:24.000Z bis 2026-12-14T23:33:48.000Z. Die angezeigte jüngste Nachricht um 00:33:48 am 15.12.2026 entspricht dem lokalen CET-Zeitpunkt. Kein Nachweis eines festen serverseitigen Zehn-Tage-Limits; lediglich beobachteter Bestand. Ein Zeitfilter auf den aktuellen Kalendertag ist für diese konkrete ungefilterte Antwort widerlegt. ID nicht als numerisch modellieren; Inhalt der Array-Elemente und Optionalität aller Felder weiter validieren.

## Bedeutung für AiTrader

Der Laufzeitnachweis geht über DOM-Scraping hinaus: Der existierende Nachrichtenservice und seine Datenmodelle können innerhalb der regulär angemeldeten Browseranwendung lesend verwendet werden. Keine Anmeldung nachgebaut und keine zusätzliche WebSocket-Verbindung geöffnet. Ob der zweite Aufruf einen neuen Serverrequest erzeugte oder eine bestehende/geteilte Subscription verwendete, ist nicht verifiziert. Keine WebSocket-Frames aufgezeichnet. Keine Artikeltexte, vollständigen Nachrichtenlisten, persönlichen Daten oder Herstellerbundles übernommen.

Der Browser-Prototyp ist keine produktionsreife API: er benötigt die vorhandene angemeldete Anwendung und versionsabhängige Angular-Interna. Eine eigenständige Java-Verbindung, externer unterstützter API-Zugang und Datenrechte sind weiterhin offen. Für den Domain-Port NewsProvider sind nun die beobachteten ID-, Zeit- und Metadatenfelder belastbar. Nachrichtenkörper und andere rein lesende Dienste können separat mit gleicher Methodik untersucht werden; ein Handelstest ist nicht erforderlich.
