# Unternehmensdaten: Geschäftszahlen und Analystenbewertungen

Zu jeder Aktie gibt es Geschäftszahlen, zu US-Werten und vielen anderen aus den Originalberichten der Unternehmen.
Fenster und Berater lesen dieselben Daten über `SecurityInformation`.

## Woher die Zahlen kommen

| Quelle | Gilt für | Liefert | Braucht |
| --- | --- | --- | --- |
| SEC EDGAR (`SecCompanies`) | alle Unternehmen, die an die US-Börsenaufsicht berichten: US-Werte, dazu SAP, ASML, Shell, Novartis und weitere | zehn Geschäftsjahre; bei US-Unternehmen acht Quartale und die letzten zwölf Monate; Umsatz, Ergebnis, Margen, Cashflow, Bilanz, Dividende, Aktienzahl | nichts, weder Schlüssel noch Kontaktangabe |
| Comdirect Informer (`InformerSecurityInfo`) | jede Aktie, die comdirect führt | Porträt mit Aktionären, Vorstand, Aufsichtsrat und Beteiligungen, fünf Geschäftsjahre, KGVe, Dividenden; nach der Anmeldung Bilanzprognose mit Revisionen, Analystenbewertungen, ihre Begründungen und die Trefferquoten der Häuser | Microsoft Edge auf dem Rechner, für die Kundenseiten die Anmeldung |
| Finnhub (`FinnhubRatings`, `FinnhubFacts`, `FinnhubQuarters`) | US-Werte | Kaufen/Halten/Verkaufen je Monat, Ergebnis gegen Schätzung, nächster Zahlentermin | Schlüssel im KeePass |

`JoinedSecurityInfo` liest Informer und SEC nebeneinander und macht daraus einen Datenbestand:

- Gleiche Zeilen heißen gleich (`FigureNames`): aus „Ergebnisse je Aktie netto“ wird „Ergebnis je Aktie“.
- Die Originalzahlen des Unternehmens gehen vor. Schätzungen und Zeilen, die nur der Informer hat, bleiben.
- Jede Zahl trägt ihre Herkunft (`FundamentalFigure.origin`), etwa „SEC EDGAR, 10-Q vom 09.12.2026, Quartal bis
  25.10.2026“. Ausgerechnete Werte sagen das („berechnet: …“).
- Ist ein Unternehmen nur über seinen Namen gefunden, zählt es erst, wenn mindestens eine Hauptzahl mit der Seite des
  Brokers übereinstimmt. So wird aus der Merck KGaA nicht die amerikanische Merck & Co. Das Protokoll nennt den Fall.
- Zählt eine Seite das Geschäftsjahr anders (Jahresende im Januar), werden ihre Jahre vorher verschoben.
- Fällt eine Quelle aus, bleibt die andere stehen. Der Grund steht als Hinweis dabei, nach einer Stunde wird es erneut
  versucht, und ein vollständiger gespeicherter Stand wird nicht durch einen lückenhaften ersetzt.

KGV, KBV und KUV hängen vom Kurs ab. Der Bestand enthält dafür Ergebnis je Aktie, Eigenkapital, Umsatz und Aktienzahl.

## Wie die SEC-Zahlen gelesen werden

`SecFigures` rechnet aus den gemeldeten Einzelwerten die Reihen: Es gilt die zuletzt eingereichte Fassung, das vierte
Quartal ist Jahr minus neun Monate, Werte je Aktie von vor einem Aktiensplit sind auf heutige Aktien umgerechnet, und
Zeilen, die ein Unternehmen seit zwei Jahren nicht mehr meldet, fehlen. Hat die SEC den neuesten Bericht noch nicht als
Daten bereitgestellt, sagt der Bestand das ausdrücklich.

Die Liste der Unternehmen liegt dem Programm bei (`company-tickers.tsv`, `us-shares.tsv`), weil die SEC ihre aktuelle
Liste nur gegen eine Kontaktangabe herausgibt. Mit Kontaktangabe wird die aktuelle verwendet.

## Was die Berater fragen können

| Werkzeug | Liefert |
| --- | --- |
| `data_company` | Porträt, Geschäftsjahre, Quartale, letzte zwölf Monate, Dividenden, Teiler für KGV, KBV und KUV, Schätzungen und nächster Zahlentermin, je Block mit Quelle und Stand |
| `data_analysts` | Urteil, einzelne Bewertungen mit Haus, Tag, Kursziel und Trefferquote des Hauses, die neueste zuerst, Verlauf der Empfehlungen; mit `house` die Begründung eines Hauses und seine anderen Bewertungen, mit `best_houses` jedes Haus einmal, das treffsicherste zuerst; ohne Anmeldung die Zahlen von Finnhub oder der Grund, warum es keine gibt |

Beide nehmen Name, ISIN, WKN oder US-Symbol. `SecurityLookup` sucht in Watchlists, Indexmitgliedern und der Liste der SEC
und erst danach beim Broker. Passt ein Name auf mehrere Unternehmen, kommt die Liste zurück und keine Vermutung.
