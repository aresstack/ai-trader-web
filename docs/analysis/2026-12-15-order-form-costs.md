# Ordermaske und Kostenvorschau – WebTrader

Stand: 2026-12-15. Nutzer hat regulär die Kaufmaske geöffnet, ein Stück eines Instruments am Handelsplatz Frankfurt ausgewählt und Orderkosten eingeblendet. Argos t1 erreichbar, PT - Mein Depot. Keine Order durch den Assistenten ausgelöst, keine Formularwerte verändert.

## Laufzeitbeobachtung

Sichtbare Komponenten: APP-ORDER-ENTRY-MODAL, APP-ORDER-ENTRY-SECTION-MANAGER, APP-ORDER-TYPE-SWITCH, APP-ORDER-MODE-PICKER, APP-ORDER-EXPIRY-PICKER, APP-ORDER-ENTRY-DEFAULT-FOOTER-LAYOUT, APP-ORDER-ENTRY-LEGAL-LINKS und APP-ORDER-COSTS. Die Kostenübersicht enthält Kaufkosten, jährliche Haltekosten, Verkaufskosten, detaillierte Gesamtkosten sowie Kostenverlauf und Renditeauswirkung. Keine persönlichen Beträge oder Kontodaten in dieses Dokument übernommen.

## Statische Codebefunde

Quelle main.db9aada47c70ba74.js. Das Order-Entry-Modal trennt Formular, Review und Informationsstufe. Formularfähigkeiten werden aus Handelsplatzinformationen (createCaps) abgeleitet; Gültigkeitsauswahl und Limit/Stop-Validierung sind eigene UI-Komponenten. Die konkreten Regeln je Handelsplatz sind nicht vollständig geprüft.

Die Kostenkomponente kombiniert die Formularzustände für neue Orders, Änderungen und Quote-Anfragen zu einer eigenständigen Kostenschätzung. Sie wartet auf ausreichende Formularinformationen, bezieht Orderrichtung, Instrument, Handelsplatz, Menge, Gültigkeit, Ordermodus, Limit, Stop und Stop-Abstand ein und unterscheidet den Anlass der Schätzung. Bei Änderung einer vorhandenen Order gibt es zusätzlich einen Bezug zur bestehenden Order. Die Kostenschätzung nutzt einen separaten fortlaufenden Service, nicht die Orderaufgabe. Ergebnis wird aus lastValue übernommen; die Darstellung verarbeitet die Liste costs und unterscheidet pending von calculationFailed. Sichtbare Modellkonzepte sind außerdem Handelswert, Handels-/Abrechnungswährung, Preisfaktor, Fremdwährungswechselkurse, Kostenbetrag und Renditeauswirkung. Keine vollständige Antwortstruktur oder Gebührenformel verifiziert.

## AiTrader-Entwurf

OrderDraft, OrderCapabilities und CostEstimate sind getrennte fachliche Modelle. Ein read-only EstimateOrderCosts-Use-Case liefert die Kostenvorschau; er löst keine Orderaufgabe aus. Schätzung und tatsächliche Abrechnung ausdrücklich unterscheiden. Gebührenregeln nicht aus einer einzelnen Anzeige ableiten. Ausstehende, nicht verfügbare und fehlgeschlagene Schätzung unterscheidbar halten; bei Formularwechsel alte Schätzungen nicht als aktuell anzeigen.

Orderausführung und Stornierung noch nicht zur Laufzeit untersucht. Weitere Orderzustände anhand statischer Quellen oder geeigneter Testumgebung untersuchen. Keine eigenständigen Backend-Aufrufe, keine Sitzungsgeheimnisse und keine Ausführungstests. Der WebTrader wurde vom Assistenten weder geschlossen noch navigiert.
