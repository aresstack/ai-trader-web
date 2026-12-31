# Übungskonto: handeln ohne echtes Geld

Orders mit Spielgeld gegen die laufenden Kurse, mit Gebühren, Dividenden und Verfall. Das Übungskonto steht in derselben
Depotauswahl wie die Depots der Bank und benutzt dieselben Fenster. Alles bleibt über einen Neustart erhalten.

## Bedienung

- **Auswählen:** oben im Depot-, Order- oder Orderlisten-Fenster. Die Auswahl gilt überall. Ein Übungskonto lässt sich
  auch ohne Verbindung ansehen.
- **Kaufen und verkaufen:** Rechtsklick auf ein Wertpapier, dann „Im Übungskonto kaufen“ oder „verkaufen“. Die Ordermaske
  öffnet sich fertig ausgefüllt und zeigt beim Tippen Kurswert, Gebühr und Summe. Im Chart gilt der Kurs unter der Maus:
  Ein Kauf darunter ist ein Limit, ein Kauf darüber wartet, bis der Kurs dorthin gestiegen ist. Ein Verkauf darüber nimmt den
  Gewinn mit, einer darunter ist der Stopp.
- **Schein auf eine Aktie oder einen Index kaufen:** Rechtsklick, dann „Passenden Schein im Übungskonto kaufen“. Das Menü
  zeigt den besten Schein aus bis zu drei Arten, die in „Mein Handel“ stehen, und was er am Ziel bringt und am Stopp
  kostet. Ein Klick füllt die Ordermaske mit Stückzahl, Ziel und Stopp aus. Im Chart ist der Kurs unter der Maus das Ziel,
  sonst eine übliche Bewegung.
- **Ein anderes Wertpapier ansehen:** Die Ordermaske zeigt immer das Wertpapier, das auch Chart und Kurse zeigen, solange die
  Kette in ihrem Titel nicht durchgestrichen ist. Was für ein anderes schon eingetragen war, geht nicht verloren:
  „Angefangene Order: …“ führt dorthin zurück.
- **Schein in Kursen der Aktie:** Neben Limit und Stop, unter Ziel und Stopp steht der passende Kurs der Aktie. Beides lässt sich
  eintippen, siehe [In Kursen der Aktie denken](schein-und-basiswert.md#in-kursen-der-aktie-denken).
- **Statt der Aktie ein Schein:** Neben dem Namen einer Aktie in der Ordermaske steht das Zeichen für Optionsscheine. Dahinter
  liegen dieselben Vorschläge, dazu „Alle Optionsscheine“ und „Alle Zertifikate“. Stehen in der Maske schon Ziel und Stopp für
  die Aktie, gelten sie. In einem Depot der Bank stehen dort nur die beiden Suchen.
- **Index in der Ordermaske:** Einen Index kann man nicht kaufen. Statt des Formulars stehen dort die Vorschläge aus dem
  Menü und die Suche nach Optionsscheinen und Zertifikaten.
- **Kleines Fenster:** Passt die Ordermaske nicht ganz hinein, bleibt „Übungsorder senden“ mit der Summe am unteren Rand.
- **Im Depot:** Ein Doppelklick auf eine Position zeigt sie in Chart und Nachrichten daneben. Bei einem Schein steht schon
  nach einem Klick unter den Positionen, wie viel Zeit und Bewegung er noch braucht.
- **Menge:** Stück, Anteil am Guthaben oder am Bestand, oder ein Betrag in Euro. Gerechnet wird mit dem Kurs, für den das
  Geld reichen muss: Ein Kauf, der auf einen höheren Kurs wartet, bekommt entsprechend weniger Stück.
- **Menge nach dem Verlust:** „Höchstens 100 € Verlust“ im selben Menü trägt so viele Stück ein, dass am Stopp nicht mehr als
  dieser Betrag verloren geht, beide Gebühren eingerechnet. Betrag und größter Einsatz stehen in „Mein Handel“. Wer dort selbst
  etwas eingestellt hat und mehr riskiert, bekommt in der Maske den Vorschlag „Mit 76 Stück höchstens 100 € Verlust“.
- **Was dabei herauskommt:** Eine Zeile sagt es nach allen Gebühren in Euro: „Am Ziel etwa +240 €, am Stopp etwa −130 €“, bei
  einem Kauf ohne beides „Im Plus ab 5,22 € (+4,1 %)“, bei einem Verkauf „Ergebnis etwa +45 €“. Dieselbe Zeile steht in der
  Rückfrage und in der Ordermaske für ein Depot der Bank. Dort zählen deren Preisliste und der Einstand aus dem Depot
  (`OrderOutlook`, `BankOutlook`). Nennt die Liste nicht alle Kosten, etwa an einer Börse im Ausland, fehlt die Zeile dort.
  Kann ein Kauf zu zwei Preisen zustande kommen, zählt der teurere.
- **Verfügbar:** Depot, Ordermaske und Fußzeile nennen dieselbe Zahl, das Geld für den nächsten Kauf. Was offene
  Kauforders festhalten, steht im Tooltip.
- **Ziel und Stopp:** beim Kauf gleich mit festlegen. Nach der Ausführung liegen beide als Verkaufsorder im Depot, eine
  Ausführung streicht die andere. Der Stopp muss unter dem Einstieg liegen, das Ziel darüber, auch wenn später einer der
  Preise geändert wird. Ändert sich die Stückzahl des Kaufs oder wird nur ein Teil ausgeführt, gehen beide mit.
- **Was nicht geht, steht sofort da:** Reicht das Guthaben nicht oder passt ein Preis nicht, sagt es die Ordermaske schon beim
  Tippen, und nach dem Senden kommt der Grund statt der Rückfrage. Dazu gehört ein Stopp auf der falschen Seite des Kurses,
  der sofort verkaufen würde. Verglichen wird mit dem Kurs des Handelsplatzes, an dem die Order liegt. Ein Berater, der eine
  Order vorbereitet, bekommt denselben Satz. Dafür probiert `PracticeBroker` die Order oder die Änderung an einer Kopie der
  Bücher aus.
- **Eine abgelehnte Order ändert nichts:** Der Stopp, der schon im Depot liegt, bleibt wirksam, wenn der neue nicht passt.
- **Doppelklick:** Bis feststeht, was aus einer Order wurde, nimmt die Ordermaske keine zweite an.
- **Rückfrage vor dem Senden:** aus, ein Klick oder zwei Klicks, im Menü „…“ der Ordermaske. Sie gilt nur für die Übung.
  Orders an die Bank fragen immer.
- **Meldungen:** Jede Ausführung steht in den Meldungen an der Glocke, auch eine sofortige. Schließt sich die Ordermaske
  nach dem Senden, sagt eine Karte, worauf die Order wartet.
- **Neu, umbenennen, neu beginnen, Gebühren, Buchungen:** Menü „…“ im Depotfenster. Vorgabe sind 10.000 € Spielgeld.
  Die Buchungen dürfen offen bleiben: Was gerade passiert, steht sofort oben. Wie im Depot steht dort die WKN, der Name im
  Tooltip, und was angehakt ist, bleibt; reicht die Breite nicht, wird gescrollt.
- **Im Chart:** Einstand, offene Orders, Stopp und Ziel als Linien mit „Übung“. Die Linie einer Order lässt sich ziehen.

## Wie ausgeführt wird

- Ein Kauf zahlt den Briefkurs, ein Verkauf bekommt den Geldkurs des gewählten Handelsplatzes. Nie der letzte Kurs, nie
  die Mitte.
- Nur während der Handelszeiten und nie auf einem veralteten Kurs. Sonst wartet die Order, und die Orderliste sagt, worauf.
- War das Programm aus, holt es die Zeit beim nächsten Start mit Minutenkerzen nach, im Zweifel gegen den Nutzer: Eine
  Lücke wird zum Eröffnungskurs ausgeführt, eine Kerze mit Ziel und Stopp zählt als Stopp. Die
  Buchung sagt „nachgeholt“.
- Gebühren kommen aus der [Preisliste der Bank](../domain/gebuehren.md) (`CostPlanning`). Nennt sie für eine Order keine,
  gilt die einstellbare Gebühr des Übungskontos, und die Buchung sagt „angenommen“.
- Bewertet wird zum Geldkurs, also zu dem, was ein Verkauf jetzt brächte. Fremdwährung wird beim Kauf, beim Verkauf und
  bei der Bewertung umgerechnet. Was nachgeholt wird, rechnet mit dem Wechselkurs seines Tages. Kurse in Pence („GBp“,
  „GBX“) zählen als Hundertstel eines Pfunds.
- Fehlt der Wechselkurs noch, wartet eine Ausführung darauf. Sie geht nicht verloren, auch keine nachgeholte.
- Dividenden, Fälligkeit eines Scheins und das Auslösen einer Barriere bucht das Konto von selbst.

Die Regeln stehen in `OrderMatching` und gelten auch für die Demo-Depots. Dort gewinnt und verliert man deshalb ebenfalls.

## Wann ein Knock-out-Schein endet

`PracticeUpkeep` verfolgt den Basiswert, sobald die Verbindung steht. Bedingungen und Basiswert kommen aus `ProductLinks`,
der einen Stelle für beides, und werden laufend übernommen, weil Emittenten die Barriere täglich verschieben.

- Die Barriere gilt als berührt, wenn der Basiswert sie erreicht, live oder in den nachgeholten Minutenkerzen. Indizes
  zählen in Punkten.
- Kommen keine Minutenkerzen, zählt der laufende Kurs allein. Gefragt wird höchstens einmal in der Minute, und nach drei
  vergeblichen Versuchen bleibt die Lücke offen.
- Stellt der Emittent danach noch einen Geldkurs, war es keine Berührung, und der Schein läuft weiter. So beendet eine
  falsche oder veraltete Barriere keinen Schein.
- Liegt die Barriere vor dem Basispreis, zahlt das Konto den Restwert aus, sonst verfällt der Schein wertlos.

Nach der Anmeldung und nach neuen Wechselkursen sucht `PracticeBroker.lookAgain()` sofort, was vorher fehlte.

## Warum keine Übungsorder die Bank erreicht

`OrderDesk` hat zwei getrennte Schalter: einen für die Bank, einen für die Übung. Jeder hat ein eigenes `ManageOrders`
und einen eigenen `OrderTradingPort`.

- Der Übungsbroker (`PracticeBroker`) kennt keine Verbindung. Er bekommt nur den lesenden Teil der Marktdaten.
- Vor dem Schalter der Bank steht `BankOrdersOnly`. Eine Order für ein Übungskonto lehnt er ab, bevor er weiterreicht.
- Übungskonten haben eigene Kennungen (`PracticeAccounts`). `RoutedAccounts` fragt für sie nie die Bank.
- Wird das Depot gewechselt, während die Rückfrage offen ist, geht die Order nirgendwohin.
- Auf einer echten Verbindung bleibt der Schalter der Bank gesperrt, und die Leitung lässt keine Order durch
  ([Ordermanagement](../domain/order-management.md)).

Geprüft in `PracticeOrderSafetyTest`, `PracticeSafetyTest` und `OrderPathsTest`.

## Welche Scheine angeboten werden

`ProductOffers` bestimmt die Fragen an die Produktsuche (`FittingProducts`), `ProductMenu` zeigt die Antworten:

- Arten, Einsatz, höchster Verlust und Haltedauer kommen aus „Mein Handel“, die bevorzugte Art steht oben. Wer dort nur
  steigende Kurse handelt, bekommt keine Puts. Wer nur Aktien kauft, sieht den Eintrag nicht.
- Ein Kurs im Chart gilt als Ziel, wenn er 2 bis 40 Prozent entfernt ist. Der Stopp liegt halb so weit auf der anderen
  Seite.
- Gesucht wird nur, solange das Menü offen ist.
- Die Stückzahl passt zum Stopp: Wird er erreicht, kostet der Kauf höchstens den Verlust je Trade. Deshalb gehen Ziel und
  Stopp mit in die Maske.

## Für andere Fenster

```java
PracticeDesk practice = context.research().find(PracticeDesk.class).orElse(null);   // null: kein Übungskonto

practice.prepare(new PracticeTicket(instrument, listing, OrderDraft.Side.BUY, stueck, limit, stopp, ziel, "Idee: Rücksetzer"));
List<PracticePosition> positions = practice.positions();
Subscription following = practice.broker().onReport(account -> Platform.runLater(this::refresh));
```

- `prepare` öffnet die ausgefüllte Maske und sendet nie. Senden kann nur der Knopf in der Maske. Ohne `limit` wird billigst
  gekauft, `stopp` und `ziel` dürfen fehlen. Bei einem Verkauf ist `stopp` der Kurs, unter dem verkauft wird. Soll ein Kauf
  erst warten, bis der Kurs steigt, nennt `from` diesen Kurs, und `until` sagt, bis wann eine Order gilt.
- `PracticePosition` nennt Bestand, Einstand mit Gebühren, Kaufkurs, Geldkurs, Ergebnis, Stopp, Ziel und Herkunft.
- `openModel(besitzer, name, betrag)` legt ein Musterdepot an, etwa für einen Berater. Dort handelt nur, wer es angelegt
  hat, mit `place(konto, kennung, order)` im Hintergrund. In den Konten des Nutzers geht jede Order über seine
  Bestätigung.
- `onEvent` meldet Ausführungen, Verfall und Dividenden.

Werkzeuge der Berater: `practice_read` liest Konten, Positionen, Orders und Buchungen, `practice_order_prepare` füllt die
Maske aus. Senden kann nur der Nutzer.

## Wo es liegt

`practice/` im Datenverzeichnis: je Konto eine Datei `uebung-1.json`, dazu `einstellungen.json`. Wer neu beginnt oder
löscht, verliert nichts: Der alte Stand wird in `practice/archiv` weggelegt. Eine Datei, die sich nicht lesen lässt, wird
nicht überschrieben. Der Demo-Modus hat eigene Übungskonten in seinem eigenen Verzeichnis.
