# Orderdienste des Web-ProTraders: abgelesener Datenvertrag

Stand: 2026-12-28. Quelle: öffentlich ausgeliefertes Hauptbundle `main.a9270e1dcffe11ae.js` des
Web-ProTraders (ohne Anmeldung abrufbar, nur gelesen). Es wurde keine Anfrage an einen Orderdienst
gestellt, keine Order aufgegeben, geändert oder gestrichen und keine Preisanfrage gesendet.
Alles hier ist aus dem Programmcode abgelesen und nicht mit einer echten Antwort verglichen.

## Anfragen

Alle Anfragen sind JSON-Texte mit `type` und `token`. „Einmalig“ heißt: der Client sendet die
Anfrage genau einmal und liest Antworten, bis eine den Vorgang abschließt.

| Dienst | Art | Felder |
|---|---|---|
| `costs` | lesend, fortlaufend | `parameters`, optional `orderId` (bei Änderung) |
| `simpleCreateOrder` | einmalig, verbindlich | `parameters`, `accountId` |
| `changeOrder` | einmalig, verbindlich | `orderId`, `parameters` (ganze Orderform) |
| `cancelOrder` | einmalig, verbindlich | `orderId` |
| `confirmOrder` | einmalig, verbindlich | `orderId` |
| `createQuoteRequest` | einmalig | `accountId`, `parameters` |
| `acceptQuoteRequest` | einmalig, verbindlich | `orderId` |
| `order` | lesend | `orderId` |
| `tradeExchanges` | lesend | – |

`parameters` einer neuen Order: `type` (`buy`/`sell`), `instrumentId`, `exchangeId`, `size` (Zahl),
`mode`, `limit`, `stop`, `stopOffset` (`{value, percent}`), `expiry`, `aon`, `billingCurrencyId`, `phase`.
Für `costs` zusätzlich `requestType` (`simpleCreateOrder`, `changeOrder` oder `createQuoteRequest`)
und ohne `aon`, `billingCurrencyId`, `phase`. Für eine Preisanfrage nur `type`, `instrumentId`,
`exchangeId`, `size`.

- `mode`: `market`, `limit`, `stopMarket`, `stopLimit`, `trailingStopMarket`, `bracketMarket`.
  Limit gehört zu `limit`, `stopLimit`, `bracketMarket`; Stop zu allen Stop-Formen und `bracketMarket`;
  `stopOffset` nur zu `trailingStopMarket` (dort verlangt der Client zusätzlich einen Stop).
- `expiry`: `{type:"gfd"}`, `{type:"gtc"}`, `{type:"gtd", value:"JJJJ-MM-TT"}`, `{type:"ioc"}`.
  Ausführungszusätze gibt es nur tagesgültig bei `market` und `limit`: „sofort oder verfallen“ ist
  `ioc`, „alles oder nichts sofort“ ist `ioc` mit `aon: true`, „alles oder nichts“ ist `gfd` mit `aon: true`,
  Eröffnungs- und Schlussauktion sind `phase` `OA` bzw. `CA`.

## Antworten

Orderdienste antworten mit `{orderId, progress: [{status, message}], quote}`. Es zählt der letzte
Eintrag von `progress`: `received` und `waiting` laufen noch, `confirmationNeeded`, `failed`,
`succeeded` und `unknown` schließen ab. Bei `confirmationNeeded` hält der Broker die Order mit
Hinweisen zurück, bis `confirmOrder` folgt. `quote` trägt `bid.price`, `ask.price` und `expiryTime`
(Millisekunden); der Käufer bekommt den Briefpreis.

`costs` antwortet mit `{costs: [...]}`. Ein Eintrag trägt `instrumentName`, `wkn`, `orderType`, `size`,
`tradePrice {value, currencyId}`, `tradePriceFactor`, `totalTradeValue`, `exchangeName`,
`invoiceCurrencyId`, `currencyId`, `buyRate`, `sellRate`, die Gruppen `buyCosts`, `holdCosts`,
`sellCosts` mit `elements [{description, elementType, value, balance, contribution}]` sowie
Summen (`totalCost`, `totalCostRoiPercent`, `totalOwnCosts`, `totalThirdPartyCosts`,
`totalProductCosts`, `durationCostsFirstYear`, `…SecondYear`, `…SellYear`). `balance` ist der Betrag
in Abrechnungswährung, `value` der in Handelswährung.

Eine Order trägt ihre Form nicht direkt, sondern in `events [{type, orderState}]`: es gilt der letzte
Eintrag mit `type` `report`, während einer laufenden Anfrage (`requestPending`) der letzte mit
`request` oder `receipt`. `orderState` enthält `status`, `size`, `mode`, `limit`, `stop`, `expiry`, `aon`,
`phase`. Die Seite steht in `type` der Order. Paare (`structure` ungleich `single`) führen ihre
Teile in `legs`. Handelsplätze nennen ihre Orderformen in `createCaps` (`mode`, `expiry`,
`quoteRequest`, `aon`, `phases`); LiveTrading-Plätze haben `groupName` `LiveTrading`.

## Umsetzung im AiTrader

- `TbmxOrderCostPort`: Kostenauskunft, in der App verdrahtet. Fehlende Beträge bleiben leer.
- `TbmxOrderTradingPort`, `TbmxLiveTradingPort`: fertig gebaut, aber gesperrt. `TbmxReadOnlyGuard`
  weist `simpleCreateOrder`, `confirmOrder`, `changeOrder`, `cancelOrder`, `createQuoteRequest` und
  `acceptQuoteRequest` ab, bevor ein Zeichen die Anwendung verlässt, dazu jeden unbekannten Dienst, dessen
  Name nach einer Handlung klingt. Einen Schalter dafür gibt es nicht; die Freigabe ist eine Codeänderung
  nach ausdrücklicher Entscheidung. Alle Sperren: [Ordermanagement](../domain/order-management.md).
- Nicht kodiert, weil nicht sicher abgelesen: OCO (`bracketMarket`), Folgeorders, Ultimo und der
  Anfangs-Stop einer Trailing-Stop-Order. Solche Entwürfe werden abgelehnt, nichts wird gesendet.
- Tests: `TbmxOrderServicesTest` mit erfundenen Antworten, `NoOrderReachesTheBankTest` für die Sperre an der Leitung.

## Offen

1. Eine echte `costs`-Antwort mit der Tabelle oben vergleichen (Ordermaske, Schaltfläche „Kosten“).
2. Ob `changeOrder` wirklich die ganze Form erwartet und wie `unknown` in der Praxis aussieht, zeigt
   sich erst mit einer echten Order.
