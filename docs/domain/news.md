# Nachrichtendomäne – vertiefte Analyse

Stand: 2026-12-15. Quellen und Evidenzstufen: [Analyseübersicht](../analysis/README.md).
Status: statische Clientanalyse, keine vollständige API-Spezifikation.

## Legacy-Modell (Codebefunde)

Quellen auf AiTrader dev unter app/src/main/java/de/xtpro/xtpclient/application/core/news/:

| Klasse | Verantwortung |
|---|---|
| News | Metadaten, nachladbarer Body, Cache, Lucene-Index, formatierte Überschrift |
| NewsManager | Identität und Aktualisierung von Nachrichten, Cache, letzte Meldung je Instrument, Verteilung an Listener |
| NewsRequestManager | Historische Abfragen, Filter, Abfragefortschritt, Abbruch, Cache, laufende Aktualisierung |
| NewsRequestNode | Abfrage-/Wartezustand (aus Nutzung in NewsRequestManager erschlossen) |
| NewsListener | Benachrichtigung über eingehende Meldungen |
| NewsBodyRecipient | Asynchroner Artikeltextempfang |

News.java, Blob bd97d2b9b9f53bb76bf2868ff8de629cb94a9f05: id (int), providerID, created, modified, prio, products, source, keywords, isins (String[]), headline, country. Aktualisierung über set() invalidiert den Body-Cache. obtainBody() liefert gecachten Text oder fordert den Body über QuoteNetHandler an. SoftReference ist ein Implementierungsdetail und keine fachliche Anforderung.

NewsManager.java, Blob f5416e1e72a9927df9e215c7e13cbe574816c870: vorhandene Meldungen werden anhand ihrer ID aktualisiert. Der Index der letzten Meldung je Instrument bevorzugt neuere modified-Werte; bei gleichem Zeitstempel wird eine vorhandene Meldung bei einer historischen Antwort nicht durch eine andere verdrängt. Listener erhalten die Meldung mit optionaler Request-ID.

NewsRequestManager.java, Blob b1445d3bf73b90c3cf20222abdb2c7218c056d26: Instrument- und Länderfilter, Textsuche und Zeitraum. Die Backend-Abfrage unterscheidet Headline-Suche und frühesten Änderungszeitpunkt; weitere Filter werden im Client angewandt. Abfragen können einen vorhandenen Cache nutzen, auf Ergebnisse warten oder bei einem Startmarker NOW direkt als abgeschlossen gelten und anschließend Live-Updates empfangen. Separate Completion-, Reset- und Update-Callbacks; Update-Typen ADD, CHANGE, REMOVE, PROGRESS. Nach Reconnect erneute Abfrage möglich (rerequest).

News.isActiveInRange(): Meldungen werden berücksichtigt, wenn created <= Ende und max(created, modified) >= Beginn. Diese inklusive Intervallüberlappung ist ein konkreter Legacy-Fachbefund, nicht automatisch die Web-Semantik.

## Web-Modell (Codebefunde)

Bundle main.db9aada47c70ba74.js: Nachrichtenliste und Metadaten werden als JSON abonniert, Body separat als Text. Im UI wird lastValue für die fachlichen Daten verwendet; der Empfangsumschlag ist nicht die fachliche Nachricht.

| Fundstelle | Beobachtung |
|---|---|
| 9182.a703e825e08bb975.js | Nachrichtenansicht ohne explizite Filter; Zeilenidentität id |
| 8344.9f3d13d6cdcddb80.js | Desktop-Newswidget: Filter anhand optional gewähltem Instrument; Anzeige modifiedTime, headline, sourceId, id; Artikeltext für ausgewählte Meldung |
| 3839.62f89b56f4295ac7.js | Detailansicht lädt Metadaten und Body getrennt; countryIds[0], instrumentIds als Liste |
| main.db9aada47c70ba74.js | Instrumentbezogene Nachrichtenliste; gemeinsame JSON-/Text-Subscription-Abstraktion |

Kein expliziter Zeitfilter im untersuchten Desktop-Aufruf. Serverseitiger Default (z.B. heute, jüngste N Meldungen oder rollierender Zeitraum) ist nicht belegt. Dass nach Mitternacht eine einzige Meldung sichtbar war, beweist den Default nicht.

## Eigenes Modell (Entwurf)

NewsId: providerbezogene opaque Identität; keine Annahme numerischer ID oder ISIN-Gleichheit.
NewsHeadline: ID, Quelle, Überschrift, Erstellungs-/Änderungszeit, Instrumentreferenzen, Länder; optionale Priorität, Keywords, Providerreferenz.
NewsArticle: NewsHeadline plus separat geladener Inhalt; Textformat und Sprache explizit, sobald geklärt.
NewsQuery: optionaler Zeitraum, Instrumente, Quellen, Länder und Suchtext; Fähigkeiten pro Provider ausweisen.
NewsFeed: initialer Snapshot und anschließende Änderungen; Zustand LOADING, READY, ERROR, DISCONNECTED und CLOSED; leere Liste ist ein gültiger READY-Zustand.

Vorgeschlagene lesende Use Cases: ListNews, GetNewsArticle, SubscribeNews, SearchNews (falls Anbieter unterstützt). UI-Use-Case OpenNews bleibt davon getrennt. Ports für NewsProvider und SubscriptionHandle; Rückgabe und Cancellation unabhängig von Swing/JavaFX/React/MCP.

## Befund am bestehenden AiTrader

demo/usecase/OpenNewsUseCase.java und OpenNewsUseCaseImpl.java (Blobs cb363ac7b1ffea78c32c343064d069019456726e und 9a19496a7418c621cd7776621e74007b2d794bc0): öffnet nur ein Fenster.

demo/ui/swing/news/AiTraderNewsPanel.java, Blob d2cad51f3749a825c7da16de79bfff4faacb8a2a: tryLoadNewsAsync setzt zunächst den Ladestatus; nach Modelwechsel ruft es setRangeAndFilter auf und setzt unmittelbar „Nachrichten geladen“, nicht erst im Completion-Callback. Eine Ausnahme außerhalb des abgefangenen environment()-Aufrufs kann den Status unverändert lassen. reload() setzt den Status nicht entsprechend dem Request-Zustand. Auswahl bietet Heute (HistoryRange.TODAY, erster Eintrag) und Alle (AbsoluteHistoryRange.ALL). Die Ursache des beobachteten hängenbleibenden Status ist noch nicht zur Laufzeit nachgewiesen; keine Reparatur durchgeführt.

## Tests und offene Fragen

Synthetische Fixtures: leere Liste, erste Meldung, gleiche ID mit neuer Version, Body nachladen, Instrumentfilterwechsel, veraltete Antwort nach Auswahlwechsel, Abbruch, Reconnect, Fehler und Tageswechsel (Zeitzone). Web-Feldtypen, Erstellungszeit, Bodyformat, Zeitgrenzen, Umfang der Filter und Lösch-/Update-Semantik über unterstützte Schnittstellen verifizieren. Daten-/Weitergaberechte klären. Keine Kundendaten in Fixtures.
