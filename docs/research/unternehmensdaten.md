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

`SecFilings` holt, was ein Unternehmen gemeldet hat, `SecFacts` liest es ein und `SecFigures` rechnet daraus die Reihen:

- Es gilt die zuletzt eingereichte Fassung. Einladungen zur Hauptversammlung zählen nicht: Sie wiederholen den Gewinn oft
  in Millionen, ohne es zu sagen.
- Das vierte Quartal ist das Jahr minus neun Monate, beide aus Berichten mit demselben Stand.
- Werte je Aktie von vor einem Aktiensplit sind auf heutige Aktien umgerechnet (`ShareSplits`).
- Melden Unternehmen unter zwei Namen zwei Umsätze, zeigen Kosten und Ergebnis, welcher der ganze ist.
- Die letzten zwölf Monate sind die Summe der vier Quartale. Hat sich ein Unternehmen gerade von einem Teil getrennt,
  zählen die älteren Berichte diesen noch mit. Eine Summe daraus wäre falsch, deshalb fehlt sie dann.
- Zeilen, die ein Unternehmen seit zwei Jahren nicht mehr meldet, fehlen.

Der Screener rechnet mit denselben Zahlen, siehe [Ganze Märkte](../architecture/ganze-maerkte.md).

Die Liste der Unternehmen liegt dem Programm bei (`company-tickers.tsv`, `us-shares.tsv`), weil die SEC ihre aktuelle
Liste nur gegen eine Kontaktangabe herausgibt. Mit Kontaktangabe wird die aktuelle verwendet. `us-shares.tsv` ordnet einer
ISIN Symbol und Nummer zu, auch bei Unternehmen mit Sitz im Ausland wie Accenture oder Garmin. Ein neues Indexmitglied mit
US-Symbol braucht dort eine Zeile, sonst schlägt `SecDirectoryTest` fehl.

### Berichte, die in den Daten fehlen

Die SEC führt einen Bericht unter der Nummer nur eines seiner Einreicher. Was ein Versorger oder eine Immobilienfirma
zusammen mit einer Tochter einreicht, steht deshalb manchmal nur bei der Tochter. `SecFilings` vergleicht die Zahlen mit
dem Verzeichnis der Berichte und sucht die fehlenden dort: Die Antwort über eine Zahl aller Unternehmen (`frames`) nennt zu
jedem Bericht die Nummer, unter der er liegt. Einige Berichte stellt die SEC erst Wochen später als Daten bereit, wenige
gar nicht. Fehlen dadurch Zahlen, sagt der Bestand, welcher Bericht fehlt.

### Dividenden

Die Dividende je Aktie steht oft unvollständig in den Daten. Der Reihe nach gilt:

1. der Betrag, den ein Bericht für das Quartal oder das Jahr nennt, auch wenn er nur beim Tag der Zahlung steht,
2. was alle Aktien zusammen bekommen haben, geteilt durch ihre Zahl. Die Herkunft beginnt dann mit „geschätzt“. Passt das
   in den meisten Jahren nicht zu dem, was das Unternehmen selbst nennt, gibt es keine Schätzung: Dann bekommen auch
   Partner in Teilen des Unternehmens Geld,
3. für ein Jahr und die letzten zwölf Monate die Summe ihrer vier Quartale.

Nennen die Berichte einer Zeit gar keine Dividende, steht dort 0 mit der Herkunft „keine Dividende in den Berichten bis …“.
Fehlt nur der Betrag je Aktie, bleibt er offen, und die Zeile „Ausschüttungssumme“ sagt, was alle zusammen bekommen haben.
Zwei Fehler bleiben, weil die Berichte selbst sie enthalten: Arch Capital nennt die Sonderdividende von 2024 auch für
2025, und bei Rocket fehlt die von 2025.

### Neue Unternehmen und Berichte aus dem Ausland

Wer neu an der Börse ist, hat noch keinen Jahresbericht. So lange zählen seine Quartale (`CompanyFigures.lastQuarter`):
Fenster und Berater vergleichen das letzte mit demselben Quartal des Jahres davor. Unternehmen aus dem Ausland berichten
meist nur einmal im Jahr (20-F, 40-F). Reicht eines seine Quartalszahlen als Mitteilung ein (6-K), wie Arm, zählen auch die.

Bei allen anderen stehen die Quartale neben den Jahren. `CompanyFigures.everyQuarter()` nennt alle, `lately()` das letzte
neben demselben im Vorjahr und `running(Zeile)` die letzten zwölf Monate einer Zeile, bei Vermögen und Schulden den Stand
am Ende des letzten Quartals. `running(Zeile)` ist leer, solange das letzte Quartal noch zum letzten ganzen Jahr gehört:
Dann wäre beides dasselbe.

## Was die Berater fragen können

| Werkzeug | Liefert |
| --- | --- |
| `data_company` | Porträt, Geschäftsjahre, Quartale, letzte zwölf Monate, Dividenden, Teiler für KGV, KBV und KUV, Schätzungen und nächster Zahlentermin, je Block mit Quelle und Stand |
| `data_analysts` | Urteil, einzelne Bewertungen mit Haus, Tag, Kursziel und Trefferquote des Hauses, die neueste zuerst, Verlauf der Empfehlungen; vor alten Bewertungen und Häusern mit wenigen Prognosen steht „Vorsicht“, nach den Grenzen in den Einstellungen; mit `house` die Begründung eines Hauses und seine anderen Bewertungen, mit `best_houses` jedes Haus einmal, das treffsicherste zuerst; ohne Anmeldung die Zahlen von Finnhub oder der Grund, warum es keine gibt |

Beide nehmen Name, ISIN, WKN oder US-Symbol. `SecurityLookup` sucht in Watchlists, Indexmitgliedern und der Liste der SEC
und erst danach beim Broker. Passt ein Name auf mehrere Unternehmen, kommt die Liste zurück und keine Vermutung. Mit „DAX“
oder „Gold“ meint niemand ein Unternehmen, das ähnlich heißt (`InstrumentDirectory.noShare`): Die Antwort sagt, wofür der
Name steht, und dass deshalb nichts fehlt. Sind die neuesten Zahlen eines Unternehmens älter als 18 Monate, steht das dabei.
