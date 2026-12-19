# Orderformen und Handelsplatz-Fähigkeiten

Stand: 2026-12-19 (Ticket #15). Alle Orderformen bleiben unverbindliche Entwürfe; es wird nichts an den Broker übermittelt.

## Modell

| Baustein | Ort | Aufgabe |
|---|---|---|
| `OrderDraft` | core/domain | Entwurf mit Typ, Preisen, Trailing-Abstand, Gültigkeit, Ausführungszusatz und optionaler Folgeorder. Prüft nur handelsplatzunabhängige Widersprüche. |
| `OrderCapabilities` | core/domain | Was ein Handelsplatz für ein Listing annimmt: Ordertypen, Gültigkeiten, Zusätze, Mindestmenge, Stückelung, Preisabstufungen, Trailing-Grenzen, Folgeorders. Herkunft `CONFIRMED`, `SYNTHETIC` oder `UNKNOWN`. |
| `OrderCapabilitiesPort` | core/port | Lesende Quelle der Fähigkeiten. Ohne bestätigten Vertrag `OrderCapabilities.unknown(...)`. |
| `OrderFormRules` | core/application | Leitet ab, was die Ordermaske anbietet, und prüft einen Entwurf gegen die Fähigkeiten. |
| `ReviewOrderDraft` | core/application | Lokale Prüfung inkl. Kurswertschätzung für Trailing Stop, OCO und Folgeorder sowie Befunden aus `OrderFormRules`. |

Ordertypen: Market, Limit, Stop, Stop-Limit (Basistypen) sowie Trailing Stop und OCO. Gültigkeiten: tagesgültig, bis Datum, bis auf Widerruf, bis Ultimo; ohne Auswahl gilt der Standard des Brokers. Zusätze: IOC und FOK, nur für Market und Limit.

## Fachregeln

- **Trailing Stop**: Abstand absolut oder in Prozent (unter 100 %), weder Limit noch Stop. Anfangs-Stop für die Schätzung: Verkauf vom Geldkurs nach unten, Kauf vom Briefkurs nach oben.
- **OCO**: Limit und Stop erforderlich. Verkauf: Limit über dem Stop; Kauf: Limit unter dem Stop. Kurswertschätzung mit dem Stop (ungünstigere Seite).
- **Folgeorder**: genau eine, ohne eigene Folgeorder, nur Basistyp, gleiches Instrument; die Ordermaske legt sie am selben Handelsplatz in Gegenrichtung mit gleicher Menge an. Sie wird separat geschätzt, aber nicht gegen das Guthaben geprüft, weil sie erst nach Ausführung aktiv wird.
- **Unbekannte Fähigkeiten**: Die Maske bietet die bisherigen Basistypen weiter an, kennzeichnet sie als ungeprüft und bietet keine erweiterten Formen an. Ein Entwurf mit erweiterter Form wird mit `CAPABILITIES_UNKNOWN` abgelehnt, statt eine mögliche Falschauswahl zuzulassen.
- **Bekannte Fähigkeiten**: Nicht angebotene Formen erscheinen nicht. Bedingte Felder (Limit, Stop, Trailing-Abstand, Datum, Zusatz, Folgeorder) werden nur eingeblendet, wenn die gewählte Form sie braucht.

## Vorlage im alten Pro-Trader

Der Java-Pro-Trader desselben Herstellers (Repo Miguel0888/AiTrader, nur Konzepte übernommen) führte je Handelsplatz Flags für Market, Limit, Stop-Market, Stop-Limit, Trailing Stop (absolut und prozentual mit Minimum, Maximum und Schrittweite), OCO (Gruppen- oder Einzelorder), IOC/FOK sowie Gültigkeit bis Datum/Widerruf oder nur Ultimo. Ohne Handelsplatzdaten war dort keine Orderform erlaubt. Folgeorders konnten weder Trailing Stop noch OCO sein. Das neue Modell bildet diese Fähigkeiten brokerneutral ab.

## Adapter

- **comdirect/TBMX**: liefert `unknown`, solange Request und Schema von `createCaps`/`tradeExchanges` nicht bestätigt sind. Es wird keine geratene Anfrage gesendet.
- **Demo** (`DemoOrderCapabilities`): synthetische Profile `XETRA` (alle Formen), `OTC` (nur Market/Limit) und `REGIONAL` (Trailing in Prozent, Ultimo). Keine Regeln eines echten Handelsplatzes.

## Nächster Schritt

In einer angemeldeten Websitzung die `createCaps`-/`tradeExchanges`-Antwort für ein Listing anonymisiert dokumentieren, dann einen TBMX-Adapter mit Quelle `CONFIRMED` ergänzen.
