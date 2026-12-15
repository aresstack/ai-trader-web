# Time & Sales und volumengestützte Analyse

Stand: 2026-12-15. Legacy-Codebefunde und fachlicher Entwurf; Web-Abgleich unvollständig.

## Quellen

- app/src/main/java/de/xtpro/toolkit/history/HistTick.java, Blob ddfb21f28ee90c362ce9451c1e5faede9efc09f2.
- app/src/main/java/de/xtpro/toolkit/TickDate.java, Blob 99aacb11ca0374d63c3911dfe47946b71d1b6127.
- app/src/main/java/de/xtpro/xtpclient/application/model/TimeSalesModel.java, Blob 896d870cab6c62d1c30262c55ef4dbb5ee419004.
- app/src/main/java/demo/ui/swing/timesales/AiTraderTimeSalesPanel.java, Blob 124755829285cff4b0f43b1bc1221bae54f64aaa.

## Ereignismodell

HistTick enthält type, when (TickDate), val (double), size (int) und flags (String). Die Typen sind LAST, ASK, BID, HIGH, LOW, PRE, OPEN, IND, PHASE. TickDate vergleicht zuerst den Zeitwert in Millisekunden, danach den uniquifier. Gleichheit eines HistTick berücksichtigt zusätzlich Typ, Preis, Menge und Flags. Dies ist eine Legacy-Ereignisidentität, keine garantierte weltweit eindeutige Trade-ID.

TimeSalesModel.TimeSalesHistory nutzt TickHistoryManager (LAST, BID, ASK, IND). Das Modell hält je Historie die letzten drei Werte für Last, Bid und Ask, einen Leseindex und kumulierte Werte. LAST aktualisiert den Umsatz und die Menge, IND aktualisiert die Last-Anzeige ohne Umsatzbeitrag. BID/ASK ändern den jeweiligen Quote-Zustand; bei identischem TickDate kann ein noch nicht gesetztes Bid/Ask-Feld mit einer vorhandenen Tabellenzeile zusammengeführt werden. Die Tabellenzeile enthält neben aktualisierten Ereignissen auch fortgeschriebene Quote-Werte. Deshalb ist eine Tabellenzeile nicht mit einer einzelnen Ausführung gleichzusetzen.

Der Modellcode erlaubt mehrere Handelsplätze und sortiert Zeilen absteigend nach maximalem TickDate, bei Gleichstand nach Börsensymbol. Mindestgröße beeinflusst die sichtbaren Last-Zeilen, nicht die bereits berechnete kumulative Menge. Die Bedingung updMask != 2 bzw. LAST-only ist konkret im Code sichtbar; aus dem Namen updMask sollte kein allgemeines Maskenverhalten abgeleitet werden. Das bestehende AiTraderTimeSalesPanel instanziiert das Hersteller-Swing-Modell, setzt updMask=7, COLUMNMAP_FULL und TODAY, verbindet es bei Auswahl mit InstrumentExchange und löst den UI-Refresh aus. Es gibt dort keinen eigenständigen fachlichen Datenport.

## Bereits implementierter VWAP

TimeSalesModel.updateFromHistory akkumuliert je TimeSalesHistory bei LAST:
- kumulierter Betrag = Summe aus Menge mal Preis, wobei der Preis in die Währung des gewählten Listings umgerechnet wird;
- kumulierte Menge = Summe der LAST-Mengen;
- VWAP = kumulierter Betrag / kumulierte Menge, sofern Menge positiv ist.

Reset erfolgt beim reloadTable. Das ist ein laufender, auf die geladene Historie bezogener VWAP pro History/Handelsplatz, nicht automatisch ein marktweiter oder börsensitzungsbezogener VWAP. Ein als Preis oder Größe fortgeschriebener Tabellenwert darf nicht erneut zum VWAP beitragen. Die Legacy-Akkumulatoren verwenden double und int; Präzision, Overflow, Währungsumrechnung und Korrekturen gehören in Tests eines eigenen Modells.

## Eigener Core (Entwurf)

MarketEvent als fachlicher Ereignistyp, getrennt in QuoteUpdate, TradeTick und gegebenenfalls IndicativePrice/TradingPhase. ListingId, EventTime, optionale providerseitige EventId/Sequence, Preis, Menge, Währung und Qualitäts-/Korrekturinformation. Empfangszeit und Handelszeit unterscheiden. Eine aggregierte Tabellenprojektion darf nicht als Rohdatenquelle für Indikatoren dienen.

TimeSalesProjection erstellt Anzeigezeilen aus dem Eventstrom; VwapAccumulator verarbeitet ausschließlich als zulässig klassifizierte Trade-Ereignisse. WindowPolicy bestimmt explizit den Zeitraum (Handelssitzung, frei gewähltes Fenster etc.). Werte und Zeitreihen gehören nicht in Swing-TableModels.

Weitere Indikatoren als Entwürfe, nicht als nachgewiesene Legacy-Funktionen:
- Delta = aggressives Kaufvolumen minus aggressives Verkaufsvolumen pro Intervall.
- CVD = kumuliertes Delta im definierten Fenster.
- Imbalance = eindeutig definierte Orderbuch- oder Handelsvolumenkennzahl; beide Varianten unterscheiden.
- Intensity = Anzahl oder Menge pro Zeiteinheit; Maßeinheit dokumentieren.
- VWAP = preisgewichtete Summe / Menge.

Aggressorseite ist im bisher untersuchten HistTick-Feldmodell nicht als eigener Wert vorhanden. LAST oder Preisrichtung allein beweist weder Kauf- noch Verkaufsaggressor. Optional geschätzte Klassifikation anhand verfügbarer Quotes nur mit dokumentierter Methode, Zeitbezug, UNKNOWN-Fall und Qualitätskennzeichnung. Keine Vermischung von L2-Mengen und tatsächlich ausgeführtem Umsatz.

## Web-Abgleich und Grenzen

Bereits dokumentiert: tickHistory und ticker sind getrennte fachliche Services, ticker enthält Last/Bid/Ask und Tageswerte. Die Existenz des timeAndSales-Ansichtstyps war im Hauptbundle sichtbar. In diesem Durchgang war der Argos-Tab nicht mehr verfügbar (Unknown tab t1); das konkrete Time-&-Sales-Web-Modell, Flags, Ereignisidentität, Aggressorseite und Sequenz-/Update-Semantik wurden nicht neu überprüft. Keine Behauptung über identische Payloads.

## Synthetische Tests

- Zwei echte Trades in derselben Millisekunde mit verschiedener Sequenz bleiben erhalten.
- Wiederholung desselben Ereignisses verändert Umsatz nicht (sofern Identität gesichert).
- Bid/Ask und IND verändern den VWAP nicht.
- Trades zu 100 mit Menge 10 und 102 mit Menge 30 ergeben VWAP 101,50 und Menge 40.
- Anzeige-Mindestmenge verändert den zugrundeliegenden VWAP nicht, sofern das Analysefenster unverändert bleibt.
- Unbekannte Aggressorseite, fehlendes Quote, verspätetes Ereignis, Tageswechsel, Handelsplatzwechsel und Währungskonvertierung.
- Replay und inkrementelle Verarbeitung ergeben dieselbe Projektion für dieselben akzeptierten Ereignisse.
