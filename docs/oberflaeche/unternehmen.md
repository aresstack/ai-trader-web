# Unternehmen: alles über eine Firma in einem Fenster

Das Fenster „Unternehmen“ (`PanelKind.COMPANY`) ersetzt die früheren Fenster „Analysten“ und „Kennzahlen-Chart“. Ihre
Einträge im Menü gibt es weiter. Sie öffnen dasselbe Fenster gleich im passenden Reiter.

| Reiter | Was darin steht | Eintrag im Menü |
| --- | --- | --- |
| Profil | was die Firma macht, wie groß sie ist, wem sie gehört, wer sie führt, woran sie beteiligt ist | Unternehmen |
| Bilanz | gemeldete Zahlen der letzten Jahre, das neueste zuerst; davor die letzten 12 Monate, sobald seit dem letzten Jahr ein Quartal gemeldet ist; auf Wunsch die letzten acht Quartale | |
| Prognose | erwartete Zahlen neben dem letzten gemeldeten Jahr, darunter die Schätzungen heute, vor 1 und 3 Monaten und vor 1 Jahr | |
| Dividende | Beträge, Rendite und Tage der letzten Jahre | |
| Analysten | Kaufen, Halten, Verkaufen, darunter jede Bewertung mit Begründung | Analysten |
| Kennzahlen | Veränderung, Tief, Hoch, Schwankung und Beta von 1 Woche bis 5 Jahre, Durchschnitte, darunter der [Kennzahlen-Chart](../kennzahlen-chart.md) | Kennzahlen |

## Bedienung

- Jedes Fenster merkt sich, welcher Reiter vorn steht. Wer zwei nebeneinander sehen will, etwa Analysten und Kennzahlen, zieht
  einen heraus. Er bekommt ein eigenes Fenster und kommt genauso zurück, auch mit Rechtsklick oder Strg+Umschalt+R. Auch die
  Reihenfolge lässt sich ändern. Was dabei gilt, steht unter [Reiter herausnehmen](reiter.md).
- Ein Klick auf eine Zeile klappt sie auf. Es ist immer nur eine offen. ↑ und ↓ wählen, Enter oder Leertaste klappt um,
  → auf, ← und Esc zu. Die offene Zeile bleibt im sichtbaren Bereich.
- Hinter einer Zahl der Bilanz stehen ihre Erklärung in einfachen Worten und die Jahre als Säulen.
- Unter der Überschrift der Bilanz steht, wie das letzte Quartal gegenüber demselben im Vorjahr war. Daneben wählt man
  „Jahre“ oder „Quartale“, das Fenster merkt es sich. Die Wahl gibt es nur, wenn die Quelle Quartale kennt, also bei
  US-Firmen. Im schmalen Fenster bleiben das letzte Quartal und dasselbe im Vorjahr am längsten stehen.
- In der Spalte „12 Monate“ stehen KGV, KUV, KBV, KCV, Dividendenrendite und Börsenwert zum Kurs von heute. Vermögen und
  Schulden sind dort der Stand am Ende des letzten Quartals.
- Eine Firma, die neu an der Börse ist und noch kein ganzes Jahr berichtet hat, zeigt ihre Quartale: das letzte neben
  demselben im Jahr davor.
- Kennt die Quelle die Dividende je Aktie nicht, nennt der Reiter „Dividende“, was alle Aktien zusammen bekommen haben. Dass
  eine Firma nichts zahlt, steht nur da, wenn die Quelle das sagt.
- Ein Index und ein ETF haben keine Bilanz und keine Analysten. Dort ist nur „Kennzahlen“ wählbar, ein Satz führt zu den
  Aktien darin. Der gewünschte Reiter ist mit der nächsten Aktie wieder da.
- Bei einem Schein zeigt das Fenster die Aktie dahinter. Das erledigt der Rahmen des Fensters, siehe
  [Schein und Basiswert](../architecture/schein-und-basiswert.md).
- Ein Rechtsklick bietet dasselbe wie überall, im Reiter „Analysten“ dazu „Alarm bei neuer Analystenbewertung“.
- Im schmalen Fenster fallen zuerst die älteren Jahre und die unwichtigeren Spalten weg. Namen und Zahlen werden nie
  abgeschnitten. Was wann weicht, steht in `ColumnPlan` und am Anfang des jeweiligen Reiters.

## Analysten

Die Tabelle ist nach jeder Spalte sortierbar, am Anfang nach Datum mit der neuesten Bewertung zuerst. Die Wahl bleibt
gespeichert und gilt für alle Aktien. Im schmalen Fenster ohne Spaltenköpfe wählt man die Reihenfolge über der Liste oder
im Menü des Fensters unter „Sortieren“.

| Spalte | Regel |
| --- | --- |
| Pfeil | das Urteil selbst: grün nach oben für Kaufen, grau nach rechts für Halten, rot nach unten für Verkaufen |
| Kursziel | in der Währung des Hauses; das kleine Dreieck sagt, ob das Haus sein Ziel angehoben oder gesenkt hat |
| Abstand | vom Kurs heute bis zum Ziel, umgerechnet mit `CurrencyRates`; fehlt der Kurs oder der Wechselkurs, steht „–“ da und der Hinweis sagt, warum |
| Trefferquote | Anteil der eingetroffenen Prognosen des Hauses, daneben klein die Zahl der Prognosen; Häuser ohne Quote stehen beim Sortieren am Ende |

Alte Bewertungen und Häuser mit wenigen Prognosen werden nur blasser. Ihr Platz in der Tabelle ändert sich dadurch nicht.
Ab wann das gilt, stellt der Nutzer unter Einstellungen, „Firmen und Derivate“ ein: älter als 6 Monate und weniger als 10
Prognosen sind die Vorgaben, beides lässt sich ausschalten. Den Grund nennt der Hinweis an der Zeile.

Aufgeklappt zeigt eine Zeile den Text der Agentur, die Quelle, die Trefferquote und bis zu fünf weitere Analysen des
Hauses. Der Text wird erst jetzt geladen und danach behalten. Der Hinweis der Agentur auf Interessenkonflikte ist vom Text
getrennt und hinter dem Info-Symbol zu lesen.

## Code

- Reiter und Fenster: `CompanyTab`, `PanelSettings.CompanySettings`, `WorkspaceCommand.ConfigureCompany` und
  `ShowQuarters` im Kern.
  `PanelKind.window()` sagt, welches Fenster ein Eintrag öffnet, `PanelState.entry()` umgekehrt, welcher Eintrag zum
  Reiter vorn gehört. `FormerLayouts` übernimmt gespeicherte Arbeitsbereiche mit den alten Fenstern. Welche Reiter in
  einem Fenster stehen, sagt `CompanySettings.views()` (`FixedViews`); „Unternehmen“ kann also aus mehreren Fenstern bestehen.
- Was die Reiter sagen, berechnet `application.briefing` ohne Oberfläche: `CompanyFacts`, `CompanyPortrait`,
  `FigureTable` (`reported` für die Jahre, `quarters` für die Quartale), `Expectations`, `DividendYears`, `PriceSpans`.
  Was die Aktie heute kostet, legt `FigureTable.today` mit `StockBriefing.ratios()` darüber, denn das ändert sich mit
  jedem Kurs und die Tabelle selbst nur mit neuen Zahlen. Reihenfolge und Grenzen der Bewertungen stehen in
  `application.analysts`: `RatingRow`, `RatingColumn`, `RatingWeight`; die Reihenfolge ist ein `application.list.ListOrder`.
- Die Oberfläche liegt in `demo.ui.fx.research.company`. `CompanyWindow` hält die Reiter, `CompanyWork` rechnet im
  Hintergrund, jeder Reiter ist ein `TabContent`. Zieht einer um, nimmt er seinen Inhalt mit (`leave`, `enter`), und was gerade
  noch berechnet wird, kommt im neuen Fenster an. Ein Reiter spricht mit seinem Fenster deshalb nur über `PageLink`.
- Eine aufklappbare Liste ist ein `FoldList` aus `Line`s, ihre Köpfe zum Sortieren ein `SortHead`. Beides benutzt auch das
  Fenster [Insidergeschäfte](insidergeschaefte.md).
- Berater lesen den Reiter vorn vollständig und finden jede Zeile der anderen Reiter dieses Fensters über ihren Namen
  (`CompanyPresentation`). Zeigt einer auf eine Zeile eines anderen Reiters, kommt dieser nach vorn.
- `RatingWeight` ist ein Dienst (`ResearchServices.find(RatingWeight.class)`): Wer Bewertungen woanders zeigt oder
  erklärt, fragt dort mit `doubt()`, ob eine alt ist oder das Haus kaum Prognosen hat.

## Einen Reiter ergänzen

1. Eintrag in `CompanyTab` mit Namen, und ob es ihn auch für einen Index gibt.
2. Die Antwort in `application.briefing` berechnen und testen, in `CompanyAnswers` aufnehmen.
3. Eine Unterklasse von `TabContent`: `show()` füllt sie, `items()` nennt den Beratern ihre Zeilen.
4. In `CompanyWindow` eintragen, eine Anleitung in `school/howto/unternehmen.json` schreiben.

Herausziehen, Zurücklegen und Speichern gehen damit von selbst. Ein gespeicherter Arbeitsbereich zeigt den neuen Reiter in
jedem Fenster „Unternehmen“ an seinem üblichen Platz.

## Was gespeichert wird

Welche Reiter ein Fenster hat, in welcher Reihenfolge, welcher vorn steht und die Wahl zwischen Jahren und Quartalen stehen im
Arbeitsbereich. Reihenfolge und Grenzen der Bewertungen stehen in
`~/.aitrader/research/briefing/ratings.json`. Geschäftszahlen, Bewertungen und Berichte liegen, wo
`SecurityInformation` sie ablegt.
