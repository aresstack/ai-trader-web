# P8 Kursquellen zusammenführen und bewerten

Stand: 2026-12-22. Ergänzt die Datenversorgung (P2) um den Vergleich mehrerer Kursquellen je
Basiswert. P8 liest über `TradingData`; der einzige eigene Webabruf ist die Morgan-Stanley-Produktseite (siehe Anbieter).

## Was es tut

Für einen Basiswert werden alle erreichbaren Quellen nebeneinandergestellt, in eine Währung
umgerechnet, gegeneinander geprüft und je Verwendungszweck wird die beste gewählt.

| Quelle | Art (`PriceKind`) | Woher | handelbar |
|---|---|---|---|
| Kurse aller Handelsplätze des Basiswerts | `VENUE_QUOTE` | `TradingData.listings` und `quote` | nur bei aktueller beidseitiger Quote |
| Basiswertindikation des Emittenten | `ISSUER_INDICATION` | Feld im `ProductSheet`, dessen Label „Basiswert“ und „Kurs“ enthält | nie |
| Rückrechnung aus linearem Produkt | `DERIVED_LINEAR` | Mitte aus Geld und Brief ÷ Bezugsverhältnis, bei Fremdwährung × Wechselkurs | nie |
| Rückrechnung aus Turbo Long | `DERIVED_APPROXIMATE` | wie oben plus Basispreis; Aufgeld bleibt unberücksichtigt | nie, nur Anzeige |
| Fremdquelle, z. B. Screener | `THIRD_PARTY` | über `PriceSource` eingehängt | nie |

Klassische Optionsscheine, Discount-, Bonus- und Faktorprodukte werden nie zurückgerechnet
(`LinearProduct.fromTerms` lehnt sie mit Begründung ab). Ein Zertifikat unbekannter Bauart gilt
als unbestätigt, bis der Nutzer es bestätigt.

## Anforderungen je Verwendungszweck (`UsePolicy`, Startwerte)

| Zweck | Höchstalter | Verzögerung | Indikation / abgeleitet | Bedingung |
|---|---|---|---|---|
| Analyse | 5 Tage | beliebig | ja / ja | – |
| Kurswarnung | 60 s | höchstens 60 s, bekannt | ja / ja, nur bestätigte Leseregel | nicht veraltet |
| Orderentscheidung | 15 s | keine | nein / nein | aktuelle beidseitige Handelsplatzquote |

Die Zahlen sind Startwerte und über `MarketDataModule.create(..., policies)` änderbar.

## Qualitätsnote (`PriceGrade`)

A handelbar, Echtzeit · B Echtzeit, indikativ · C abgeleitet, nicht handelbar · D verzögert ·
E veraltet · F unplausibel · – nicht verfügbar.

Plausibilität: Ab drei aktuellen Quellen gilt die Mitte aller als Maßstab, bei zweien der jeweils
andere Kurs. Toleranz je Art 0,5 % (Handelsplatz), 0,75 % (Indikation), 1,0 % (abgeleitet), 1,5 %
(Fremdquelle). Eine verzögerte Quelle, die abweicht, gilt nicht als falsch, sondern als
nachhängend (`QUOTE_SOURCE_LAGGING`).

## Schutz gegen Verwechslung

- `PriceCandidate` lässt `tradable` nur bei `VENUE_QUOTE` mit Geld und Brief zu (Ausnahme im Konstruktor).
- `ConsolidatedPrice.price(use)` gibt alles außer Handelsplatzkursen als `DataQuality.MODEL`
  weiter; `Sourced.fresh()` ist dann leer, ein Entwurf kann darauf nicht aufbauen.
- `ConsolidatedPrice.orderReady()` ist nur bei einem aktuellen handelbaren Kurs wahr.
- Schwellenprüfung (`threshold`): „bestätigt“ nur durch einen Handelsplatzkurs, sonst
  „möglicherweise erreicht, Bestätigung ausstehend“.

## Echtzeitfreischaltung

`MarketDataAggregation.coverage(instrument)` liest je Handelsplatz aus dem gelieferten Kurs ab, ob
er in Echtzeit, verzögert oder gar nicht kommt. Das ist eine Beobachtung der laufenden Sitzung,
keine Auskunft über gebuchte Kurspakete.

## Anbieter und automatisierter Zugriff (`ProviderRegister`, gelesen am 22.12.2026)

| Anbieter | Befund | Umgang |
|---|---|---|
| comdirect (eigene Sitzung) | genutzt | einzige Abrufquelle |
| Morgan Stanley Zertifikate | Kopieren nur mit vorheriger Zustimmung; der Nutzer hat sie nach eigener Angabe eingeholt (22.12.2026); Kurse indikativ, ggf. verzögert | Basiswertindikation von der Produktseite (`MorganStanleyIndicationSource`), je Seite höchstens alle 15 s, Abstand zwischen Abrufen 2 s, Fehler 2 min und unbekannte Produkte 24 h gemerkt; abschaltbar mit `-Daitrader.quotes.morganstanley=off`; im Demo-Modus aus; Zwischenspeicher und Abrufgrenze gelten für alle Fenster gemeinsam; bis zur Bestätigung an der echten Seite (`READING_CONFIRMED`) nur für die Analyse, nicht für Kurswarnungen |
| Tradegate (Website) | automatisierte Zugriffe und Speichern der Kurse ausdrücklich untersagt | kein Abruf; Kurse über die Brokersitzung |
| Lang & Schwarz (Website) | Kopien nur privat und nicht kommerziell; automatisierter Abruf nicht geregelt | kein Abruf |
| Finviz | Screener-Modul | dort; Werte lassen sich als `THIRD_PARTY` einhängen |

Das ist eine Lesart der veröffentlichten Bedingungen, keine Rechtsberatung.

## Dateien

- core `domain/trading/marketdata/**`: `PriceKind`, `PriceUse`, `UsePolicy`, `PriceCandidate`,
  `PriceGrade`, `SourceRating`, `ConsolidatedPrice`, `MarketPhase`, `LinearProduct`,
  `ThresholdCheck`, `VenueCoverage`, `ProviderAccess`.
- core `application/trading/marketdata/**`: `MarketDataAggregation`, `MarketDataModule` (Einstieg),
  `PriceSource` (Erweiterungspunkt), `PriceRater`, `UnderlyingRequest(s)`,
  `ProviderRegister`, die drei eingebauten Quellen.
- adapter-comdirect `adapter/comdirect/quotes/**`: `MorganStanleyIndicationSource`, `IssuerProductPage`. Die Seite wird als
  Fließtext über ihre deutschen Beschriftungen gelesen; ein Wert außerhalb der Tagesspanne der Seite wird verworfen.
- adapter-demo `adapter/demo/trading/marketdata/DemoPriceSources`: synthetische Indikation,
  Tracker und nachhängende Fremdquelle zum Demo-Basiswert.
- desktop `demo/ui/fx/panel/QuoteSourcesPanel` (das Fenster), `demo/ui/fx/research/quotes/QuotesFeature`, Styles in
  `research-quotes.css`. Was das Fenster sagt, steht in core `application/exchanges/PriceOrigin`.

Keine eingefrorene Datei und keine Integrationsdatei wurde geändert.

## Einbindung

`QuotesFeature.install` registriert das Fenster für `PanelKind.QUOTE_SOURCES` („Kursquellen“) und gibt ihm die Aggregation
aus `context.trading()` mit; `TradingDesk` wächst dafür nicht. Das Fenster steht nicht im Menü: Hinein führt die letzte Zeile
im Fenster „Kurse“. Was es zeigt, beschreibt [Kurse und Börsenplätze](../../oberflaeche/kurse-und-boersenplaetze.md).
Wer Kurse für Warnungen oder Analysen braucht, ruft `MarketDataModule.create(environment, data)`
und nimmt `consolidate(...).price(PriceUse.…)`.

Die Fachklassen liegen unter `…/trading/marketdata/**` in core, weil sie vor der Zuweisung der
Verzeichnisse `…/research/quotes/**` entstanden; sie überschneiden sich mit keinem anderen Paket.

## Befehle und Ergebnis

```
./gradlew :ai-trader-core:test :ai-trader-adapter-demo:test --tests '*marketdata*'
AITRADER_FX_TEST=1 xvfb-run -a ./gradlew :ai-trader-desktop:test --tests demo.ui.fx.panel.QuoteSourcesPanelTest
```

## Stand je Datenpfad

| Pfad | Stand |
|---|---|
| Handelsplatzkurse über `TradingData` | nur Fixture (Live-Beleg liegt bei P2) |
| Echtzeit/verzögert je Handelsplatz | nur Fixture |
| Emittentenindikation aus dem Produktblatt | unverifiziert: Label auf der echten Seite nicht belegt, Zeit ist Abrufzeit |
| Rückrechnung aus linearem Produkt | nur Fixture; Produkte müssen als linear bekannt sein |
| Wechselkurs | über `TradingData.fxRate`: EUR/USD live belegt, sonst Referenzkurs der EZB (dann ist auch der umgerechnete Kurs nur so aktuell wie dieser) |
| Morgan-Stanley-Indikation von der Produktseite | unverifiziert: nur gegen nachgestellte Seiten getestet, nie gegen die echte Seite gelaufen. Ob der erste echte Abruf gelang, steht danach im Fenster [„Datenquellen“](../../architecture/datenquellen.md) und im Protokoll |
| Abruf anderer Emittenten- oder Börsenseiten | fehlt, bewusst (siehe Anbieter) |

## Einschränkungen

- Es gibt keine Liste bestätigter linearer Produkte; sie werden aus den Bedingungen des gewählten
  Produkts erkannt oder der Anfrage mitgegeben. Eine gespeicherte Liste je Basiswert fehlt.
- Verwaltungsgebühren, Dividendenabschläge und Rollverluste eines Trackers werden nicht herausgerechnet.
- Die Handelsphase kennt nur die Sitzungszeiten des Kalenders, keine echte Vor- und Nachbörse.
- `follow` fragt im festen Takt ab (Standard im Panel 5 s) statt auf Kursereignisse zu reagieren.
